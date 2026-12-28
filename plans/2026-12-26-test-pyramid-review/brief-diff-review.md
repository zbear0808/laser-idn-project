# Diff review: the shared brief

**Status:** In progress (2026-12-28)   **Last verified against:** a81e778e8

Review the merged branch `test-pyramid-review/review`: `git diff b011aba79 a81e778e8`. The owner approved every ★ in `00-overview.md` § 4. The cuts are listed in `01` to `04`, the rules in `05`. Don't reopen what he approved; check that it was built correctly.

**What to look for, most important first**

1. **Lost coverage.** A deleted or shrunk test whose rule no remaining test holds. For each cut, name the test that stays. Start with the cuts the report marks *Read*, and with anything cut that the report doesn't list or says to keep. A cut that a lane kept back on purpose is fine.
2. **Conditions the report set** (rows or assertions to add first, tests to move instead of delete): each one done?
3. **New or changed tests that can't fail,** or that check something other than their name says.
4. **Safety stage, oracles, walks and bad-value rows:** none may be lost or loosened, except the test pattern's golden (D3).
5. Leftovers: unused helpers, fixtures or requires, and text in `src/`, `docs/`, `.agents/` or `test-resources/` that names a deleted test or file.

**How to prove one:** copy the tree outside the repo (`git archive a81e778e8 | tar -x -C <scratch>`), break `src/` there, and run only the namespaces that should go red (`clj -M:mac-arm:test -n <ns>`; a UI test: `clj -M:test-ui:mac-arm:test-ui-headless -n <ns>`). Do that for every *Read* cut you doubt, about 5 to 15 in all, one JVM at a time. Delete the scratch copy after. Never edit the worktree: suites run there.

**Report:** the file your prompt names, uncommitted. Each finding has file:line, what is lost, the `src/` change that now goes unnoticed, the exact fix, a severity (blocker / should-fix / nit) and *Read* or *Ran*. Reply with the findings and a verdict: **land**, or **fix first**.
