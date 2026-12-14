# Alpha plans: shared brief for planners

**Where:** worktree `/Users/zubair/Documents/github/laser-idn-worktrees/alpha-readiness`, branch `alpha-readiness/review` (base `origin/master` `ae55a75c`). Read the code there. Write **only** your own plan folder `plans/2026-12-13-<slug>/` (`00-plan.md`, plus `01-contract.md` for a tier-2 plan). Never commit; the session commits.

**Read first:** `.agents/rules/planning-guide.md` (follow it exactly: template, tiers, rule 13 questions with a ★), `plans/2026-12-13-alpha-readiness-review/00-overview.md`, and the area reports it names for your plan. They're findings, not designs: check each claim against the code at HEAD before you plan on it, and say which you confirmed.

**Owner answers so far (2026-12-13):**
- The alpha ends "No Users Yet" for saved files and the add-on API: from the alpha on, each carries a format/API version, and a change keeps a reader for the version before it. The AGENTS.md wording change belongs to the file-format-versions plan (propose the text; don't edit AGENTS.md).
- Licence: GPL-3 plus a GPL §7 additional permission for the EPL/other libraries and for add-ons. It's being written now on branch `license-exception/notices` (LICENSE, README, `THIRD-PARTY-NOTICES.md`). Plans that ship it (installers, About) depend on it: `license-exception`.
- The alpha does advertise add-ons.
- Still open, each plan asks them as rule-13 questions where they block it: safe-by-default decisions 1 and 3, grid addressing, the version scheme, the Shows-stack cut (halve review H-1).

**Existing plans:** reuse and reference; don't duplicate. `2026-12-03-dark-means-dark` (Ready), `2026-12-03-safe-by-default` (Proposed), `2026-12-03-honest-status`, `2026-12-03-audition`, `2026-12-04-default-project.md`, `2026-11-25-manual-checks.md`, `2026-12-03-improvement-review/`, `2026-12-04-tech-debt/`. If one already covers an item, your plan says "Depends on" it, or names the phase that does the item, instead of planning it again.

**Scope:** plan only; no source changes. Run at most kondo on paths or one focused test namespace. No suites, sweeps, benchmarks or `start!`. Safety-stage items (AGENTS.md § Safety Stage) are planned with the owner's yes as a rule-13 question.

**Reply:** under 3,000 characters: the plan path and tier, its phases (one line each), its rule-13 questions with your ★, and what it depends on.
