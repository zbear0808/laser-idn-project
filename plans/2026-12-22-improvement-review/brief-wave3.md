# Wave 3 (safety): shared brief for the lanes

Base: `improvement-review/wave3` (master at `9a010382`, plus the recorder's lost presses). Lanes: `improvement-review/w3-<lane>` in `../laser-idn-worktrees/improvement-review-w3-<lane>`.

The owner's yes (2026-12-23), to D10, D11 and D12 with their ★ in `00-overview.md` § 5: "You can work on everything with your recommendations." It covers these three changes and nothing else in the safety stage. The invariants in AGENTS.md § Safety Stage hold throughout; anything that would let light go somewhere new, or raise it anywhere, stops the lane.

| Lane | Items | Owns |
|---|---|---|
| calibration | D11: the test pattern's light is at most `max-brightness` after calibration too (04 #10). D12: a calibration chain that throws as a whole sends that laser dark, with an error status, as an unknown calibration effect does (04 #12) | `backend/multi_engine.clj`, `animation/test_pattern.clj`, their tests, the `verify-safety-stage` skill, the docs that describe them |
| hosts | D10: a limited, directed or multicast address is refused as an IDN host (04 #5, M3 step 2): when typed, and when a rig file, a show's rig copy, a paste or a scan brings one, whose projector then stays dark with a sentence that says why | `output/driver.clj`, `idn/driver.clj`'s host reading, `events/handlers/projector.clj`'s host edits, `status/words.clj`, their tests and docs |

- Tier 2: write the contract in your as-built note first (inputs and what is sent, as examples), and commit the pin of the behaviour you keep before the change.
- **calibration:** change the TLA+ model first and see it go red on today's code's behaviour, then the code, then the model green; its Recorded cells and sync commit move as the skill says. D11 only lowers light: prove it with a property test over random calibration chains (no channel of the sent pattern above the ceiling, every point where it was, no point lit that was dark) and show that a pattern already under the ceiling is sent bit for bit as before. The outline's own brightness rule stays. A show's frames don't change by a bit unless their chain throws.
- **hosts:** a directed broadcast depends on this machine's networks, which can change after the check: say what is checked when. An interface list that can't be read refuses only what is certain. Loopback and unicast hosts, names included, keep working; a name that resolves to a broadcast or multicast address is refused at open. If the change needs `events/safety_guard.clj`, stop and ask. `output-lifecycle-fixes` owns `backend/streaming_engine.clj` and `backend/output_runtime.clj`: don't touch them.
- Each commit that touches a safety-stage file carries `Safety-reviewed: <what and why it is safe>; the owner's yes 2026-12-23 (D11|D12|D10)`.
- Allocation scorecard before and after (`projector-frame*`). No timing: the integrator does that alone on the machine.
- As-built note: `plans/2026-12-22-improvement-review/as-built-w3-<lane>.md`. Don't edit the overview. Never `git stash`.
