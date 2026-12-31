# Brief: the plans of batch 1

**Where:** worktree `/Users/zubair/Documents/github/laser-idn-worktrees/tech-debt-phase2`, branch `tech-debt-phase2/plan`. Check both in your first shell call. Read `.opencode/agent/reviewer.md` and follow it: you write only your plan file, and don't commit. Don't start subagents.

**What:** one plan, by `.agents/rules/planning-guide.md`, for the items your message names. A lane agent who hasn't seen the review builds from it, so it must stand alone. Aim for 80 to 150 lines: decisions, contracts, example tables and `file:line`, not the story of the review.

**Read:** `00-overview.md` here; in `plans/2026-12-30-tech-debt-sweep/`: `00-overview.md` §2, §3 and §5 (the owner's answers), the findings your message names, and the `verify-*.md` that checked them, which win where they differ from the finding. The findings were read at `120e3daba`, and much has landed since: check every claim and line at HEAD. A claim that's no longer true goes out of the plan, and you say so.

**Rules for the design**
- The smallest change that removes the root cause. Where the finding proposes more than its bugs and its repeated edits justify, plan less and say what you left out. If an item isn't worth doing any more, say so with the reason; that's a good result.
- Phases that each land green and are useful alone. Each names its files, its tests (existing vars first, then **NEW**), its size and what could go wrong.
- No migration or compatibility: the app has no users.
- Behaviour the user would notice is listed in one table, before and after. Ask a question only when the owner's answers don't settle it and guessing wrong would cost rework; give options with a ★.
- Safety stage (AGENTS.md): name every listed file or fn a phase touches, or say none.
- List the files you'd own. Another plan of this batch, or a branch in the overview, may want the same file: say which part of it is yours.
- Probes: one headless script outside the repo with a timeout, never the `:test` alias without `-n`. No suites. Kill only what you started, by pid.

**Reply:** the phases in a line each, what you dropped and why, the questions if any, files shared with other plans, and the path. Under 3,000 characters.
