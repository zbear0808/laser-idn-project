# Wave 5: shared brief for the lanes

Base: `improvement-review/wave5` (master at `082331d8`). Lanes: `improvement-review/w5-<lane>` in `../laser-idn-worktrees/improvement-review-w5-<lane>`. Read `00-overview.md` (Start here, §§ 3 to 5), then each item's finding in its area file: they were read at `853fac6b`, four waves ago, so re-check each at HEAD and skip with a reason what no longer holds.

| Lane | Items | Owns |
|---|---|---|
| views | 3.1 (01 Q4, Q5, M2); the views half of 3.7 (01 Q6, less the playhead, which is gone) | `views/`, `subs/`, `subs.clj`, `css/` |
| effects | 2.10 (03 M2, M3); 3.2 (03 Q4, M4); 03 Q5 of 3.7 | `animation/`, `timeline/`, `services/`, the kondo hook |
| readers | 3.3 (05 QW6, QW7, QW8); 3.5 (06 M2, M4); 02 Q7 and M2, 06 Q5 of 3.7 | `rekordbox/`, `vibes/`, `djlink/`, `input/`, `state/`, `events/`, `scripts/`, `.agents/`, `build.clj`, the timeline tests of 3.5 |
| pacing-plan | 2.1 (04 M1): a tier 2 plan only, no code | `plans/2026-12-24-buffered-pacing/` (NEW) |

- No behaviour change in 2.10, 3.1, 3.2, 3.5 or 3.7: goldens stay bit for bit. The safety stage's files are off limits (`backend/multi_engine.clj`, `animation/safety.clj`, `animation/test_pattern.clj`, `idn/frame_rules.clj`, `events/safety_guard.clj`), and so is `effects/chain-run`'s `:clean?`: if 2.10 needs one of them, leave that part and say so.
- A speed claim quotes the allocation scorecard, or a body count for views, or says *unverified*. No timings.
- **pacing-plan:** follow the planning guide (tier 2, a contract, questions with ★). Model the add-ons' queues (FB3, ILDAWave, LSPS with replies) as 04 M1 and `verify-c.md` describe them, say what `sender-pool/plan` and `verify-output-lifecycle` mean for it, and name the tests. The owner hasn't said whether such a DAC is in use (D13).
- Focused tests only, no `git stash`, no edits to the overview. As-built note: `as-built-w5-<lane>.md`.
