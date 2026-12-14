# Alpha-readiness review: shared brief

**Question from the owner (2026-12-13):** what would limit publishing a first public **alpha** release of this app? Find code that looks really bad and shouldn't ship, things that need to change architecturally before outsiders depend on it, important missing features, and bad UX.

**Where:** worktree `../laser-idn-worktrees/alpha-readiness`, branch `alpha-readiness/review`, base `origin/master` at `ae55a75c`. Read the code there (absolute path: `/Users/zubair/Documents/github/laser-idn-worktrees/alpha-readiness`). Output folder: `plans/2026-12-13-alpha-readiness-review/`. Write only your own file there; never commit.

**What "alpha" means here:** the first build a stranger downloads, installs and points at a real laser. They expect rough edges and missing features, but not: lost work, crashes in a show, light going somewhere unsafe, being unable to install or start it, or being unable to figure out the core loop (connect a projector, make something, play it). Things that will be hard to change once outsiders have files, add-ons or habits count too, even though AGENTS.md says there are no users *yet*: the alpha is when that ends.

**Prior work:** read `plans/` (especially `2026-12-03-improvement-review/00-overview.md`, `2026-12-03-ux-review/00-overview.md`, `2026-12-04-tech-debt/00-overview.md`, `2026-12-07-consolidation-review/00-overview.md`, `2026-11-25-manual-checks.md`) for your perspective. Reference existing plans instead of re-describing them; say when a plan's finding is now fixed, still open, or stale. Don't re-report small tech debt those reviews already list unless it blocks an alpha.

**Severity scale (use this, not blocker/should-fix/nit):**
- **Alpha-blocker**: a stranger would lose work, get hurt or hurt someone, be unable to install/start/use the core loop, or we'd lock in something expensive to change.
- **Alpha-should**: embarrassing or costly, but a known-issues note would cover it.
- **Later**: fine for alpha, belongs on the beta list.

**Report shape:** Markdown: 1. Summary (3–6 sentences, with your one-line answer to "what limits the alpha" from your perspective). 2. Findings: numbered, each with file:line (or plan path), what's wrong, why it matters for an alpha, a fix with effort S/M/L, severity, and *Read* or *Ran*. 3. A short "Alpha cut line": what must be done before alpha, what can be a known issue. Be specific and evidence-based; no generic advice. Write the file early and add to it as you go. Don't run the full suites, UI suites, timing tests, sweeps, benchmarks or `start!` (other agents share the machine); focused kondo or one test namespace is fine.

**Reply:** under 3,500 characters: your top findings most severe first, the count by severity, and the report path.
