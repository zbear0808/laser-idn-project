# Consolidation review: status audit brief (2026-12-11)

**Owner's question:** where does the consolidation review stand: what's done, what's gone with other work, and what is still worth doing?

- **Worktree:** `/Users/zubair/Documents/github/laser-idn-worktrees/consolidation-status`, branch `consolidation-status/review`, at origin/master `60f1626e`. First shell call: `git rev-parse --show-toplevel && git branch --show-current`.
- **Role:** `reviewer` (`.opencode/agent/reviewer.md`; read it and follow it). Write only your status file; never commit; at most kondo on paths or one focused test namespace; no suites, no app.

## What happened since the review (read before judging a finding)

The review (`00-overview.md`, area files `01`…`09`) was read at `998732ea`. Since then master took, among others:
- the dead-code track of this same folder (`12-dead-code-plan.md`, waves 1–3, `as-built-*.md`);
- the learn-menus land (`e842569c`, 01 F3);
- finished-plans deletion (`b03807a5`, 08 F1);
- the **shrink review** (`c41d81cb`, `661b7f73`; read its plan with `git show cd9ee11f:plans/2026-12-09-shrink-review/00-overview.md` and its `10-implementation.md`; each lens report ends with a prior-findings table on this review);
- **legacy removal** (`02e266e3`: migrations and old-file readers gone);
- **zone maps removal** (`60f1626e`: zones, zone labels, zone maps, map pads, Map cycle gone; groups only);
- timeline-ui, param automation P1, ease curves.
`git log --oneline 998732ea..HEAD -- <path>` and `git log -S'<symbol>'` show what touched a finding's code.

**Still running elsewhere (don't propose touching their files without saying so):** `zmr-followups/*` lanes (zone maps removal follow-ups), `param-automation/p2`, `protocols/plan` (proposed). `scripts/lanes` lists them.

**The owner never answered this review's Q1–Q13** (`00-overview.md` § 5); some may be moot now.

## Your job

For **every** finding in your area file(s), and every § 3 item of `00-overview.md` tagged with your area:
- **Status at HEAD:** done (commit), gone (its code was deleted by other work: say which), partly done, still open, or regressed.
- For each open or partly done one: re-measure the saving at HEAD (lines, how counted), cite current `file:line`, and say whether it waits on an unanswered Q (which), an open plan, or a running lane.
- Note any **new** copy of the same kind that appeared since (new code from the lands above), briefly.

## Report

`plans/2026-12-07-consolidation-review/status-<NN>-<area>.md`:
1. Summary (3–5 sentences, with the open saving at HEAD).
2. A table: finding id · status · evidence (commit or file:line) · open saving · waits on.
3. Still worth doing: the open items ranked by saving / risk, each with steps, files, effort S/M/L.
4. Questions from § 5 that still matter for your area, restated in today's terms (rule 13), and those now moot.

Reply under 3,000 characters: open saving, top 5 open items, moot Qs, report path.
