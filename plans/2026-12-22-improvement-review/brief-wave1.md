# Wave 1: shared brief for the lanes

Base: `improvement-review/integration`. Each lane is `improvement-review/<lane>` in `../laser-idn-worktrees/improvement-review-<lane>`.

Read first: `00-overview.md` §§ 3 to 5 (the item numbers below are its), then the proposal and finding each item names in the area file, and the `verify-*.md` verdict where there is one: a verdict wins over the area file. The findings were read at `853fac6b`; re-check each citation at HEAD. If a finding no longer holds, say so and skip it.

The owner answered every D with its ★ (D13 is open and touches no lane here). The planning guide's tiers apply: a small fix needs a failing test first and no plan.

| Lane | Items | Owns |
|---|---|---|
| state | 1.2, 1.3, 1.4 (the helper and all three sites), 1.14 (D5, D6, D7) | `state/`, `events/core.clj`, `events/effects/`, `events/show_lock.clj`, `common/`, the one leak site each in `output/lsps.clj` and `input/midi_clock.clj` |
| frames | 1.1, 1.10, 1.15 (D3) | `animation/`, `services/frame_service.clj`, `routing/`, the modulator editor's Retrigger button and its handler |
| input | 1.6, 1.7, 1.8, 1.16 (D8) | `input/` except the leak site, `triggers/`, `events/handlers/input.clj`, `services/show_clock.clj` |
| views | 1.5, 0.2, 1.13 (D1, D2) | `views/` except the Retrigger button, `subs/`, the grid's click handlers, the UI tests of those |
| tooling | 1.11, 1.12, 0.1, 0.3 | `output/` except the leak site, `idn/` discovery, `dev/`, `scripts/`, `.github/`, `build.clj`, `.agents/skills/integrate/` |

- Not in this wave: 1.9, 1.17, 0.4, 0.5, and all of Phases 2 and 3.
- No lane edits the safety stage (AGENTS.md § Safety Stage). If an item seems to need it, stop and report.
- 1.1 changes what is drawn: make a frame contact sheet before and after, and name both in the as-built note.
- 1.2 makes no speed claim beyond what verify-b measured, unless marked unverified.
- As-built note: `plans/2026-12-22-improvement-review/as-built-<lane>.md`, on the lane's branch. Don't edit the overview.
