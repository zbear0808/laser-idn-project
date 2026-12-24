# Brief: review of the merged cuts

**Tree:** `/Users/zubair/Documents/github/laser-idn-worktrees/rare-failure-review`, branch `rare-failure-review/review`; the diff is `git diff origin/master...HEAD -- src test scripts docs .agents AGENTS.md`. **Role:** `.opencode/agent/reviewer.md`. Context: `00-overview.md` (the decisions and § 3), `as-built-<lane>.md`.

The branch deletes tests and the src that existed only for them. So the question is reversed from a usual review: **what can now break without anything going red, that is likelier or worse than the overview accepts?**

1. **Cuts that lean on each other.** For each removed test, the as-built and area notes name what covers it. Check that cover is still in the tree at HEAD and asserts it. The ui lane found one such pair (07 F3 and 04 F1); look for more, above all across lanes.
2. **The src diff**, line by line: behaviour that changed beyond the finding; a caller left with a wrong contract; a docstring or doc that still describes what went.
3. **Folds:** every row of the old tests that mattered is in the table, and each row can fail.
4. **Safety:** nothing in the safety stage or its tests changed; no path lets light out that didn't before.
5. Leftovers: helpers, requires, fixtures, names in docs and skills.

Reading first; a mutation only in a scratch copy of your own under `/tmp`, one named namespace at a time, and only while no gate suite runs (ask nothing, just prefer reading). Never `pkill`. Findings as blocker / should-fix / nit with file:line and a fix. Report: `plans/2026-12-23-rare-failure-review/@a00c551b<your file>.md`. Don't commit. Verdict line: LAND, LAND AFTER FIXES or DON'T LAND.
