# Tech debt sweep: brief for reviewing the build

**Where:** worktree `/Users/zubair/Documents/github/laser-idn-worktrees/tech-debt-sweep-integration`, branch `tech-debt-sweep/integration`. Check both in your first shell call. Read `.opencode/agent/reviewer.md` first and follow it: read-only, and you write only your report. Don't start subagents.

**What:** `git diff $(git merge-base origin/master HEAD)..HEAD -- <your files>`. The contracts and rulings are `01-build-phase-0-1.md` §7 to §11 and the owner's answers in `00-overview.md` §5, both in `plans/2026-12-30-tech-debt-sweep/`. Each lane's `as-built-<lane>.md` says what it did and why it deviated. Things already listed as left over in §11 or an as-built note aren't findings.

**Look for:** a case the contract covers that the code gets wrong; behaviour that changed and nobody named; an interaction with another lane's change or with Undo, New, Open, recording or SHOW LOCK; a test that would pass with its fix taken out. Prove what you can with one headless probe or one focused namespace, behind `lockf -k /tmp/tech-debt-sweep/slot1.lock`, with `clj -M:mac-arm:test -n <ns>`; a probe never uses the `:test` alias without `-n`. No full suites, sweeps or timing. Kill only what you started, by pid.

**Severity:** blocker (loses work, lights or darkens something wrongly, breaks a contract row), should-fix, nit. At most 10 findings; none is a good result.

**Verdict line:** `VERDICT: land` | `VERDICT: land after fixes` | `VERDICT: don't land`.
