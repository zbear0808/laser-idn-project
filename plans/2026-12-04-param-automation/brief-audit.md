# Param automation plan audit: shared brief

**Worktree:** `../laser-idn-worktrees/param-automation-audit`, branch `param-automation/audit`, base `origin/master` at `c41d81cb`. Read all code there. Read-only: write only your own report file in this folder; don't commit.

**The plan under audit:** `plans/2026-12-04-param-automation/00-overview.md` (PA), last verified at `6cc63379`, about 1,125 commits ago. Nothing of it is built.

**What the owner wants:** while editing a timeline show, an Ableton-style interactive automation editor: pick any modulation parameter (an effect parameter) and draw/edit its value over the show's timeline. Keyframe modulators already exist but are periodic or cue-relative.

**What every auditor produces:**
1. **Staleness:** each file:line, function and claim in the plan sections you own, checked against `c41d81cb`: still true, moved (new file:line), or wrong (what's true now). Name renamed or deleted fns, and new code since `6cc63379` the plan should reuse or must account for (e.g. the new Ease modulators and Ease In-Out keyframe curve, the shrink review's privatised fns, consolidation's deletions).
2. **Correctness and design risks** in the plan's approach for your area: things it misses, invariants it can't hold as written, places where the approach is harder than it says. Severity blocker / should-fix / nit, *Read* or *Ran*.
3. **Decisions:** for each decision in your scope, the options (the plan's recommendation, its alternative, and any option the plan missed), with concrete pros and cons grounded in this code (cost in lines and files, what it reuses, what it breaks, UX), and your recommendation with one line of reasoning. Also list decisions the plan should ask but doesn't.

Report shape: `## Summary`, `## Staleness`, `## Risks`, `## Decisions` (one `### D<n>: title` each with Options / Pros / Cons / Recommendation), `## Missing decisions`. Write the file early and add as you go. Reply with a summary under 3,500 characters and the report path.
