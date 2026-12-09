# Test pyramid: what's left

**Status:** Proposed (2026-12-08)   **Last verified against:** `af27a45b`
**Depends on:** none   **Supersedes:** none   **Related findings:** the test-pyramid review, deleted when done: `git show af27a45b:plans/2026-12-08-test-pyramid-review/00-overview.md` (and `10-build.md`, the `as-built-*.md` notes, the `review-*.md` reports beside it)

## Start here

The review's Phases 0–2 and its Phase 3.2 and 3.4 are built and on master. Its Phase 2.9 (tech-debt/02 P1–P4), 3.1 (tech-debt/06) and 3.3 (tech-debt/05 P1) stay in those plans, which carry the review's recount. Left here, each needing its own brief:

1. **`output-lifecycle-test/slow-projector-rate-test` (`^:timing`) fails on master** (77eba258, two runs; and after the build). With a frame provider that takes 250 ms a frame, the IDN driver's configuration comes about 270–278 ms apart, and the fake DAC's Stream §2.2 rule wants it every 200 or 250 ms. `config-due?` (`src/laser_show/idn/driver.clj`) is the same rule `should-resend-config?` was: the resend rides on frames, so a source slower than 250 ms a frame can't meet it. Tier 2 (a wire format): send the configuration on its own deadline, or decide the rule's bound for slow sources with the owner.
2. **The Target Zone combo** (`src/laser_show/views/components/visual_editors/custom_param_renderers.clj:417`) dispatches `:chain/update-param` from a fn handler with no `applied-control`, which the lockable-controls guard (`test/laser_show/views/applied_controls_test.clj`) can't see. The review found nothing reads `:target-zone`: check that first, then wrap the combo or delete it.
3. **Open test moves** (as-built-ui-b): 01 F10 (re-asserted strings through their pure fns) and the F9 render-only tests ui-b skipped (the shows-table cells, now-playing, the inspector, meters, cue-load, the zones chips that check undo labels, step-grid rows, the pending-pad blink).
4. **Small** (review-tl, review-ui-a): the snap combo's highlight goes stale in time-ruler mode after a tempo change (cosmetic); the timeline inspector's fps combo and the detail panel's release still dispatch from closures.
