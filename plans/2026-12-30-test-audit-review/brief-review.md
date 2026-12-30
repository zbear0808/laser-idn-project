# Test audit: the shared brief

**Status:** In progress (2026-12-30)   **Last verified against:** 120e3daba

The owner's words: "let's do a new one to make sure any new tests we added were actually useful, and maybe let's see if some other tests aren't needed anymore." Read-only: reports, no code.

**Where:** worktree `/Users/zubair/Documents/github/laser-idn-worktrees/test-audit-review`, branch `test-audit-review/review`, at `120e3daba`. Your shell may start in the main checkout, which is 66 commits behind: `cd` to the worktree in every command, or use absolute paths. Check `git rev-parse --show-toplevel` and `git branch --show-current` first. Then read `.opencode/agent/reviewer.md` and AGENTS.md § Testing there. Don't start subagents.

## What went before
- The last review read the tree at `1bee69153` and landed at `f389dcbe6`. Its reports: `git show 8a500e697:plans/2026-12-26-test-pyramid-review/<file>`, files `00-overview`, `01-events-state`, `02-ui-views-subs`, `03-animation-timeline`, `04-backend-devices`. Read the one for your area. **Don't judge its keeps again**, or the owner's decisions in it (D5: tests with the outside IDN decoder stay).
- The rare-failure audit before it: `git show a00c551b:plans/2026-12-23-rare-failure-review/00-overview.md`.
- How to judge: `.agents/skills/test-pyramid/SKILL.md` § 3 and § 4, `.agents/skills/rare-failure-audit/SKILL.md` § 2 to § 4.
- `deslop-repo/*` lanes are editing `src/` and `test/` in other worktrees now, for `or` defaults, private fns, dead vars. Skip those. Read only this worktree.

## Data, in `test-results/audit/` (gitignored)
- `added.txt`: the 222 `deftest`s that are new since `1bee69153` (`file name`). A renamed test shows as new: check with `git log -S`. `gone.txt`: the 319 that went.
- `tests.edn`, `leads.edn`, `rare.txt`: the scripts' rows. They're still being made when you start (`DONE` appears when they're complete); begin by reading, and don't run the scripts yourself.
- `ci-times/`: seconds and test name, CI run 52704047626, per OS and shard.

## A. New tests (agents 01 to 03)
You own a set of features, at every layer they touch. For each feature, line up its tests from the pure fn to TestFX and judge **every** new `deftest`, and the assertions added to old ones (`git diff -M 1bee69153 HEAD -- <paths>`):
- Which plausible `src/` change turns it red, and does another test go red on the same change? If one does, name it: the verdict is drop or fold.
- Does it check anything? Look for a test that can't fail: a wait that times out and passes, an `is` before the change could arrive, an expected value computed by the code under test, a golden CI never compares, a race it never stages.
- Is it at the lowest layer that can see the rule?
- Also say what is missing: a rule of the feature that a plausible change breaks with no test red. At most 3, each with the change and the existing test that should get the row.

Give each new test one verdict: **useful**, **shrink**, **fold into X**, **drop**, **broken** (doesn't test what it says).

## B. Older tests (agents 04 to 09)
Read in full what the last review knew only by name (its § 1 says what it read), biggest files first. Look for:
- one rule asserted at two or more layers, or once per caller; near-copies that should be one table;
- examples a seeded walk or property run in CI covers;
- tests that restate the code: a constant, default, label, map literal, CSS value, a library's behaviour;
- tests of something removed or absent; of private vars; of test helpers; a pin of a refactor that has landed;
- tests made redundant by newer ones: the features that landed since `1bee69153` replaced some older UI and handlers;
- tests that can't fail, as in A;
- setup far longer than what it checks.

## Rules
- Never propose cutting safety-stage tests (AGENTS.md § Safety Stage), IDN oracles, seeded walks, bad-value sweeps, `^:timing` tests or the scorecard.
- A test is redundant only if you name the test that stays and the `src/` change both catch. "Covered by X" is the claim that fails most, so **prove it** for your largest cuts (at least 3, more if you can): copy the tree (`mkdir -p /tmp/test-audit/<NN> && git archive HEAD | tar -x -C /tmp/test-audit/<NN>`), break `src/` there, run the test that stays and the one that goes, and see both red. Mark it *Ran*, with the break in a few words. Everything else is *Read*.
- **The machine is overloaded.** Run tests only through `test-results/audit/proof.sh <slot> <scratch-dir> -n <ns> [-n <ns>]`, which waits its turn; your slot is in your message. Put several independent breaks in one run. Unit namespaces only, no UI runs: a UI cut is proved by breaking `src/` and seeing the lower test go red, and by reading what else the UI test checks. Read the printed test count. Judge no result by time.
- No cut may lean on a test you also cut. When unsure, take the milder verdict.
- Finding little is a valid result: don't pad. Count lines from ranges (`awk`, `sed -n`), not by guess.

## Report
`plans/2026-12-30-test-audit-review/<your file>` in the worktree, written early and added to. Don't commit it. Sections:
1. **Summary:** what you read in full, and what only by name; tests and lines that could go, net of what replaces them.
2. **Findings**, largest first, numbered: file:line, test vars, lines, CI seconds, the kind, the verdict, what stays and what it catches, *Ran* (the break) or *Read*, High/Med/Low.
3. **Broken or missing tests.**
4. **Verdict table** (A only): every new test, one short row each. **Keeps that look like bloat** (B only): one line each.
5. **Why it was written:** for each kind you found, the commit and what asked for it. New since `f389dcbe6` matters most, since AGENTS.md § Testing has had "What earns a test" and "One rule, one layer" from then on. Say whether those rules were followed, and what wording would have stopped it.

Reply in under 3,000 characters: totals, the top 5 findings, broken tests, the report path.
