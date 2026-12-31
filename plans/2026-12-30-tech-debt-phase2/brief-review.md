# Tech debt phase 2: brief for reviewing the build

**Where:** worktree `/Users/zubair/Documents/github/laser-idn-worktrees/tech-debt-phase2-integration`, branch `tech-debt-phase2/integration`. Check both in your first shell call. Read `.opencode/agent/reviewer.md` first and follow it: read-only, and you write only your report. Don't start subagents. Never use `git stash`: it is shared by every worktree.

**What:** your message names a plan and its commits. The rulings are that plan, `00-overview.md` here, and the owner's answers in `plans/2026-12-30-tech-debt-sweep/00-overview.md` §5. `as-built-<lane>.md` says what was built and why it deviated. What a note already lists as left isn't a finding.

**Look for:** a case the contract covers that the code gets wrong; behaviour that changed and nobody named; an interaction with another lane, or with Undo, New, Open, recording or SHOW LOCK; a test that would pass with its fix taken out. Prove what you can with one headless probe or one focused namespace, behind `lockf -k /tmp/tech-debt-phase2/slot.lock`, with `clj -M:mac-arm:test -n <ns>`; a probe never uses the `:test` alias without `-n`. To try a break, work in a copy outside the repo. No full suites, sweeps, scorecard or timing. Kill only what you started, by pid.

**Severity:** blocker (loses work, lights or darkens something wrongly, breaks a contract row), should-fix, nit. At most 10 findings; none is a good result.

**Verdict line:** `VERDICT: land` | `VERDICT: land after fixes` | `VERDICT: don't land`.
