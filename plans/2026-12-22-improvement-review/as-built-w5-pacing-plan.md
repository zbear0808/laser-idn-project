# As built: wave 5, pacing-plan lane (2.1)

**Status:** Review

The plan is `plans/2026-12-24-buffered-pacing/`: `00-plan.md` and `01-contract.md`. No code. 04 #1, #2 and M1 still hold at `d2946e5c`: `pull-loop` hasn't changed since the review.

**Checked with** a deterministic model of the loop and of FB3, FB4, ILW and LSPS, written from their code and run from a temp folder. It isn't in the repo. At 1,853 points its counts and depths are close to `verify-c.md`'s runs. It was run for today's rule, the new rule with today's drivers, and the new rule with the plan's driver changes. No hardware, no timings. `docs-test` is green, and `plans_check` has no warning for the plan.

**What M1 didn't have, and the plan adds:**
- **M1 step 3 alone makes three drivers worse.** FB3 and FB4 count a held tail as queued, ILW's board stops 100 ms after the last points, and LSPS counts a lost frame as queued. So the add-ons land first.
- **M1's question 6** ("does any DAC need a send more often than its queue?") is answered by the firmware: ILW does.
- **BLACKOUT** would get slower on ILW and bridges without a rule of its own: the loop reads the dark latch's generation.
- **A dark queue** needs a fill level of its own, or FB3's idle thread writes blanks and its card warns all through the dark.
- **FB3 already goes dark for good** on a picture near its buffer's size (model only, *unverified* on the driver).

**Left:** the owner's answers to BP1 (this review's D13), BP2 and BP3, then P1.
