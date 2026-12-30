# Test audit: reviewing the built diff

**Status:** In progress (2026-12-30)   **Last verified against:** c0361cfe9

Read-only. Worktree `/Users/zubair/Documents/github/laser-idn-worktrees/test-audit-review`, branch `test-audit-review/integration`, diff `git diff -M origin/master...c0361cfe9`. Read `.opencode/agent/reviewer.md`, then `brief-build.md` and `built-*.md` in this folder.

The cuts were argued once already (`verify-*.md`). What nobody has looked at is the **merged tree**: five lanes cut at the same time, from a master 135 commits newer than the audit.

For each `deftest` or block that is gone in your area: open the test that is said to hold its rule, at `c0361cfe9`, and check that it exists, still asserts the rule, and wasn't itself trimmed by another lane. For each new or changed check: could it pass with the rule broken? Look for a wait that checks before the event thread is done, a `with-redefs` that hides the real path, a row in a table nobody loops over. Also leftovers: helpers, requires, fixtures and resource files nothing uses.

Prove the ones you doubt: copy the tree to `/tmp/audit-diff-<N>` with `git archive`, break `src/`, run named unit namespaces (`clj -M:mac-arm:test -n <ns>`, always `-n`). One UI test at a time only where reading can't settle it. Remove the copy at the end. The full suites run on this machine meanwhile: judge nothing by time.

No report file. Reply in under 3,500 characters: findings, worst first (a lost rule: the `src/` change that no test catches now, and the row that would), then "land" or "fix first".
