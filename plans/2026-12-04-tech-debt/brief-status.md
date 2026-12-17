# Brief: tech-debt status check (2026-12-09)

Shared context for the read-only reviewers that check what's left of the 2026-12-04 tech-debt plans.

## Where

- Worktree: `/Users/zubair/Documents/github/laser-idn-worktrees/tech-debt-status`, branch `tech-debt/status`, at `origin/master` `e842569c`. Read every file there, using absolute paths or `git -C <worktree>`. The main checkout's master is 259 commits behind, so don't read code from it.
- The plans were verified at `70b87435` (2026-12-04). Since then, 1,039 commits have landed: consolidation waves 1–3 (`plans/2026-12-07-consolidation-review/@5257d6b5`, its `as-built-*.md` and `review-*.md`), repo-deslop, the dead-code passes, learn menus, text cues, ILDA import, performance-recording phases, frame-copying phases, and others. Some of these did parts of the tech-debt plans, often without updating them.

## The task, per plan you're given

Check each phase and each finding or item of your plan against the code at HEAD, and give each one a verdict:

- **Done**: built. Cite the commit (`git log --oneline -S'<symbol>'` or `git log -G`, `git log --grep 'tech-debt/NN'`) or the file:line that shows it.
- **Partly done**: say what is left.
- **Open**: still true at HEAD. Give the current file:line, since the plan's citations have drifted.
- **Obsolete**: the code it targets is deleted, rewritten, or superseded by another plan. Say by what.
- **Changed**: the problem is still there, but its size, its location or its right fix has changed.

Also check:
- the plan's **Depends on** items and wave-3 blockers (`performance-recording` Q1/T1/Q2/T2/R1/build, `frame-copying/2` and `/4`, `cdj-follow-gaps` G1, `improvement-review` items): landed or not, with evidence;
- overlap with the consolidation review's open items (`plans/2026-12-07-consolidation-review/00-overview.md@5257d6b5` § 3, the `10-dead-*.md`, `12-dead-code-plan.md` and `13-features-*.md` files): has it taken an item, or does it contradict this plan?
- whether the owner already answered the plan's decisions (search `plans/`, commit messages with `git log --grep`, and AGENTS.md). Otherwise they're still open;
- the counts the plan's gates use (hex literals, header lines, sleeps, ids, kondo infos, reflection): recount them only when a grep or `clj -M:kondo --lint <paths>` makes that cheap.

## Rules

- Read-only: the `reviewer` agent rules apply. Write only your report file. Scratch probes go outside the repo. No commits.
- Run at most kondo on your paths, `clj -M:callgraph callers <var>` or `clj -M:callgraph dead` (scripts/callgraph.clj), or one focused test namespace (`clj -M:mac-arm:test -n <ns>`). Never the full suites, UI suites, `^:timing` tests, sweeps, benchmarks or the app. Other agents are busy on this machine.
- Say whether each verdict is *Read* or *Ran*.

## Report

Write `plans/2026-12-04-tech-debt/status-<letter>.md` in the worktree (your brief gives the letter). Write it early and add to it as you go. Use this shape, once per plan:

```markdown
## Plan NN: <title>
**Verdict:** <done | mostly done | partly done | open | obsolete>, with one line of why
### Phases
| Phase | Verdict | Evidence (commit or file:line at e842569c) | What's left |
### Findings and items not tied to a phase
(the same table, only for ones whose verdict differs from their phase's)
### Dependencies and blockers
| Depends on | Landed? | Evidence |
### Decisions
| Id | Still open? | Evidence of an answer |
### Stale in the plan
Citations, counts and lists that are wrong now (the edits a refresh would make).
### Recommended next step
One or two sentences: the smallest phase worth doing next, or "delete the plan (rule 11)" if it's done or obsolete.
```

Reply with a summary under 3,500 characters: per plan, its verdict, what's left, and the next step; then the report path.
