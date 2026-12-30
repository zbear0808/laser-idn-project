# Test audit: checking the cuts

**Status:** In progress (2026-12-30)   **Last verified against:** 120e3daba

Nine reviewers wrote `01-*.md` to `09-*.md` in this folder. You try to **refute** the cuts your message names: a drop, fold or shrink that would lose something a user or caller relies on. You didn't write them, so take nothing in them on trust. Read-only.

**Where:** worktree `/Users/zubair/Documents/github/laser-idn-worktrees/test-audit-review`, branch `test-audit-review/review`. `src/` and `test/` there are `120e3daba`. Use absolute paths or `cd` in every command: your shell may start elsewhere. Read `brief-review.md` (its Rules, and how to run a proof), `.opencode/agent/reviewer.md` and AGENTS.md § Testing and § Safety Stage. Don't start subagents.

## For each cut
1. Read the test that goes, whole, and each test named as staying. List every assertion that goes and where it is held. The usual error is a cut proved for one assertion and claimed for the test.
2. For what no named test holds: name the `src/` change that would now go unnoticed. Is it plausible, and would a user notice? Then the cut is refuted, or needs a row first: say which row, where.
3. For a UI test, ask above all what only the real scene shows: the control is wired to that event at all, focus, a key, a window, a node that updates. Another UI test counts only if it exercises the same control or component instance.
4. *Ran* claims: check that the break is the rule the test is for. Repeat it only if you doubt it. *Read* claims that are large or doubtful: run them.
5. A cut on a path that decides whether light goes out (E-STOP, BLACKOUT, Stop, audience, Master, mute, dry sessions): be strict, and list it apart for the owner.

## Running
Copy the tree to `/tmp/test-audit/v<N>` (`git archive HEAD | tar -x -C …`) and break it there. Unit: `test-results/audit/proof.sh <slot> <scratch> -n <ns> …`. One UI test or namespace, only where reading can't settle a claim: `test-results/audit/ui-proof.sh <scratch> <part of a name>` or `-n <ns>`; it is headless and waits its turn. Never a whole suite. Read the printed test count. Remove your scratch copy when you finish. Stop only processes you started, by pid.

## Report
`plans/2026-12-30-test-audit-review/verify-<N>.md`, not committed:
1. A table, one row per finding or per test where they differ: id, test, **confirmed** / **confirmed with a row first** (which row, where) / **milder** (what) / **refuted** (why), *Ran* or *Read*.
2. The refuted and milder ones, argued, with `file:line`.
3. Corrected totals for what is confirmed: tests, net lines, CI seconds.
4. The cuts on a light path, by name.

Reply in under 3,000 characters: counts by verdict, every refuted cut with its reason, corrected totals, the report path.
