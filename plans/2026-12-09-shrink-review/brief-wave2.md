# Shrink review, wave 2: shared lane brief

Plan: `plans/2026-12-09-shrink-review/10-implementation.md` (§ 4 has your lane's items; § 7 its invariants). The finding ids (e.g. `04 F1`) are in this folder's lens reports `01`…`06`, with `file:line`s; `verify-a.md` and `verify-b.md` correct some of them. The owner answered all ★ (plan, Start here).

## Role: lane (from `.opencode/agent/lane.md`)

You build one lane of a plan for another agent, which integrates the lanes. AGENTS.md is already in your context: follow it and don't re-read it; your brief gives the task, and wins where it differs from this file.

- Work and commit only in your worktree, on your branch. Never push, rebase, merge into master, delete a branch or worktree, or touch another checkout (the main one included).
- Read the plan section your brief names and re-check its citations at HEAD before you edit.
- Edit only the files your brief says you own. A change you need in another lane's file goes in your reply under "Requests for other lanes", with the exact text.
- Each behaviour change: the failing test first, run red, then the fix, run green. Record the red run in the commit body or the as-built note.
- Run focused namespaces only, never the full unit or UI suite, a 200-seed sweep, ^:timing tests or a benchmark, even if your brief or plan asks (AGENTS.md § Parallel Agents). Load targeted-ui-testing before UI work.
- No new dependencies unless your brief says so. Before you reply: kondo at `--fail-level warning` on `src test`, and the reflection check if you touched a type-hinted directory.
- Commit as you go: small, one topic each, in the repo's style. Before your last report, run the `deslop` skill on your branch's diff. `git status` is clean before you reply.
- As built: in the file your brief names, write the commits, tests run with results, deviations and why, and what's left.
- Reply in under 3,500 characters (paseo cuts at 4,000; the detail is in your as-built note): commits (hash and subject); tests and results; deviations; requests for other lanes; questions for the owner.

## For every wave-2 lane

- Your worktree and branch are in your own brief; your first shell call checks them. Base: `shrink-review/integration` (wave 1 merged, with origin/master and the review fixes).
- Re-check each finding at HEAD before editing; if one is wrong or already gone, skip it and say so in the as-built note.
- Behaviour must not change except where the plan says (the bug fixes). For a pure refactor, the focused tests that already cover the code must pass before and after; add a test only where the plan names one or a fix needs one (red first).
- One commit per item (or per small group), subject in the repo's style: `refactor(<area>): …`, `fix(<area>): …`.
- Requests for other lanes go in your reply, with exact text; don't edit their files.
- As-built note: `plans/2026-12-09-shrink-review/as-built-<lane>.md`, committed on your branch. Include the lines removed (`git diff --stat $(git merge-base shrink-review/integration HEAD)..HEAD -- src test`).
- Other agents share this machine: one focused test run at a time.
- Wave 1's as-built notes (`as-built-{output,events,views}.md`) and reviews (`review-w1-*.md`) say what already changed; re-derive every list (the private sweep especially) at your base, not from the lens reports' counts.
