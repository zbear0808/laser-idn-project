# Test review: the shared brief

**Status:** In progress (2026-12-26)   **Last verified against:** 1bee69153

The owner asked why `test/` grew about 46,000 net lines in a month while `src/` grew about 6,000, which tests are useless, and what AGENTS.md rule would stop more of them being written. Read-only: reports, no code.

Worktree: `/Users/zubair/Documents/github/laser-idn-worktrees/test-pyramid-review` (branch `test-pyramid-review/review`, at 1bee69153). Your shell starts in another checkout that is 85 commits behind: read, grep and run only under the worktree, by absolute path or with `cd` in each command. Role rules: `.opencode/agent/reviewer.md` there.

## Read
- `.agents/skills/test-pyramid/SKILL.md` § 3 and § 4 (how to judge), `.agents/skills/rare-failure-audit/SKILL.md` § 2 to § 4.
- What the last rare-failure audit decided: `git show a00c551b:plans/2026-12-23-rare-failure-review/00-overview.md`. It landed on 2026-12-23 (`ecb965d73`). Don't judge its keeps again.
- Earlier open test findings: `plans/2026-12-13-tech-debt-review/05-test-debt.md`. Mark any in your area fixed or still open.

## Data (in the worktree, gitignored; CI run 51891923590)
- `test-results/audit/tests.edn`, `leads.edn`, `impure.edn`: every row of `clj -M:test-pyramid`, a row a line, highest score first. Filter by your paths.
- `test-results/audit/rare.txt`: the rare-failure candidates at score 2 and up.
- `test-results/ci-times/`: seconds, test.

## Three passes over your area
1. **Pyramid:** judge your top 25 rows of `tests.edn`, and the leads behind them: convert, shrink to wiring, delete as redundant, keep.
2. **Redundancy by lines** (the scripts can't see this; it matters most here). Read the biggest test files and those that grew most since `994474552` (`git diff -M --numstat 994474552 HEAD -- <paths>`). Look for:
   - the same rule asserted at two or more layers (pure fn, handler, sub, view, UI test);
   - one rule tested once per caller; near-copies that should be one table;
   - example tests that a seeded walk or property in CI already covers;
   - tests that restate the code: a constant, a default, a label, a map literal, a CSS value, a library's behaviour;
   - pins and goldens recorded for a refactor that has landed, where other tests now hold the behaviour;
   - tests that something is absent or was removed; tests of private vars; tests of test helpers;
   - setup far longer than what is checked.
3. **Rare failures added since that audit:** `git diff ecb965d73 HEAD -- <paths>`, new `deftest`s only.

## Rules
- Never propose cutting: safety-stage tests, IDN oracles, seeded walks, bad-value sweeps, `^:timing`, the scorecard (both skills' don't-flag lists).
- A test is redundant only if you name the test that stays and the src change both catch. For your largest delete claims (at least 3), prove it: copy the tree with `git archive HEAD | tar -x -C <scratch>`, break the src, run the test that stays (`clj -M:mac-arm:test -n <ns>`) and see it go red. Mark those *Ran*, the others *Read*. Run named unit namespaces only, no UI runs; read the printed test count.
- When unsure, take the milder verdict. Finding little is a valid result: don't pad.
- Count lines by reading ranges, not by guess.

## Report
`plans/2026-12-26-test-pyramid-review/<your file>` in the worktree. Don't commit. Sections:
1. Summary: test lines read, lines and CI seconds that could go, as a share of the area.
2. Findings, largest first: file:line, test vars, lines, seconds, the kind (from the lists above), verdict, what stays and what it catches, *Read* or *Ran*, High/Med/Low.
3. Keeps that look like bloat but aren't, one line each.
4. **Causes:** for each kind you found, its share of the removable lines; the commit that added two or three examples and why (its message, or a rule in AGENTS.md, a skill or the planning guide that asked for it); and one sentence of rule that would have stopped it without stopping a useful test. Say where no rule would have helped.

Reply in under 3,000 characters: totals, top 5 findings, top causes, the report path.
