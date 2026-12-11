# Shrink review: shared brief

**Goal (the owner's words):** analyse the codebase through the lens of each of our cleanup / refactor / Clojure-practice / cljfx skills, and find places where the codebase can shrink.

One `reviewer` agent per lens. Each writes only `plans/2026-12-09-shrink-review/<its file>` and never commits.

- **Worktree:** `/Users/zubair/Documents/github/laser-idn-worktrees/shrink-review`, branch `shrink-review/review`, base `origin/master` at `e842569c`. Read the code here, not in the main checkout. First shell call: `git rev-parse --show-toplevel && git branch --show-current`.
- **Size today:** `src/` ≈ 76k lines, `test/` ≈ 98k lines.

## Role: reviewer (from `.opencode/agent/reviewer.md`)

You review, audit, research or plan for another agent in this repo. AGENTS.md is already in your context: follow it and don't re-read it; your brief gives the task, and wins where it differs from this file.

- Change no repo file but the report or plan file your brief names; scratch probes go outside the repo. Git: read-only commands only.
- Read and grep first. Run only what a claim needs: kondo on your paths, or one focused test namespace. Never the full suites, the UI suites, ^:timing tests, seed sweeps, the scorecard, a benchmark or the app: other agents share this machine.
- Load the skill for what you look at (AGENTS.md § Skills): targeted-ui-testing for UI code and tests; app-repl and plorer to see the live UI, in your own test-mode REPL, only when the brief allows a REPL.
- A plan follows .agents/rules/planning-guide.md.
- In a code review, also check:
  - a bad saved value (NaN, Inf, text) on a per-tick path: does it throw outside a per-cue or per-stage catch?
  - a guard with `number?` or `pos?` on a value from a file or device;
  - for each new assertion, name the source change that would make it fail;
  - new session or runtime state: what do New, Open and undo do to it, including runtime atoms such as `show-time/!runtime`?
  - a UI check after an interaction outside `ui/wait-for!`, and a check that nothing changed made once with a bare `is` right after the action, where it passes before the change could arrive.
- In a review of a branch's whole diff, also apply the `quality-review` skill's checks (structure, copies, `or` defaults, slop) and its don't-flag list.
- Each finding: file:line at the commit you read, what's wrong, why it matters, a fix, a severity (blocker / should-fix / nit unless the brief names another scale), and *Read* or *Ran*.
- Write the report file early and add to it as you go.
- Reply: findings or results, most severe first; then the verdict line your brief asks for; then the report path. With a report file, the reply is a summary under 3,500 characters (paseo cuts at 4,000).

## Prior work: read first, don't rediscover

- `plans/2026-12-07-consolidation-review/00-overview.md` (and its area files `01`…`13`, `12-dead-code-plan.md`, `dead-vars.tsv`) is a shrink review from two days ago, verified (~3,000 src / ~2,100 test lines). Some of it has landed since (e.g. learn menus, 01 F3; dead-code deletions per its `as-built-del-*.md`). For every finding of yours that it already lists, don't re-report it: put it in a short **"Prior findings"** table at the end — id, status at `e842569c` (fixed / still open / regressed), one line of evidence.
- `plans/2026-12-04-tech-debt/00-overview.md` and its phase files: open plans. Reference them; don't duplicate them; flag stale lists.
- Your value is what those missed, seen through your skill's lens.

## What to look for

Places the code can **shrink without losing behaviour**: deletions, consolidations, inlining, tables in place of boilerplate, a deeper module replacing several shallow ones. Also note the converse when you see it (code that should grow because it's copied, etc.) only if the fix shrinks the total.

For each finding give, besides reviewer.md's fields:
- **Saves:** estimated src / test lines, counted honestly (net of the helper you add). Say how you counted (`wc`, a grep count, by eye).
- **Severity:** High (big saving or hides a bug, e.g. copies that disagree) / Med / Low.
- **Read** or **Ran**.

## Limits (AGENTS.md; repeated here because they bound every lens)

- Safety stage files (AGENTS.md § Safety Stage) and outside oracles: report, never propose loosening or moving.
- The 60 Hz path (`services/`, `backend/`, `idn/`, render fns in `animation/`) needs scorecard / contact-sheet evidence for any change of shape: mark such items "needs evidence".
- cljfx subscriptions are fine-grained on purpose: never propose coarser subs. Event maps over closures in views stay.
- Tests are moved or turned into tables, not deleted for a new shape; never safety or oracle tests. A test only for dead code goes with the code.
- Type hints, `cue-timing/finite` reads, per-tick catches are required, not slop.
- Machine is shared with other running agents: kondo on your paths, `clj -M:callgraph …` (sparingly; the consolidation review's `dead-vars.tsv` may already answer), at most one focused test namespace. No suites, no app, no REPL, no benchmarks.

## Report shape

1. Summary (3–5 sentences, with the total verified saving).
2. Findings, numbered, most saving first.
3. Proposed work: Quick wins / Medium refactors / Larger efforts, each with steps, files, effort S/M/L, risk.
4. Order and dependencies on the other lenses and on the open tech-debt / consolidation plans.
5. Rejected candidates (looked shrinkable, aren't, and why) so the next run skips them.
6. Prior findings table.

Write the file early and add to it as you go. Reply: top 5 recommendations with savings, the total, and the report path, under 3,500 characters.
