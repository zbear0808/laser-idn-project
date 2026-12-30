# Tech debt sweep: brief for checking findings

You check findings that another reviewer wrote. Try to refute each one against the code; don't trust its reasoning, its line numbers or its severity.

**Where:** worktree `/Users/zubair/Documents/github/laser-idn-worktrees/tech-debt-sweep`, branch `tech-debt-sweep/review` (its code is `120e3daba`). Check both in your first shell call. Read `.opencode/agent/reviewer.md` first and follow it: read-only, and you write only your report file (don't commit it). Don't start subagents. Findings are cited as `NN #n`: finding n in `plans/2026-12-30-tech-debt-sweep/NN-*.md`.

For each finding:
1. Read the code path from the user's action to the result. Look for a guard, a caller or a later step the finding missed, and for a test or a plan (`plans/`, `docs/`) that says the behaviour is meant.
2. Reproduce it where one headless script can, through the real handlers or functions. The `app-repl` skill shows a one-shot headless probe. **Three reviewers started the whole unit suite by accident with the `:test` alias:** don't use that alias for a probe, and put a timeout on every command. Kill only processes you started, by pid; never `pkill` by name. No suites, UI suites, benchmarks or app, and keep scripts outside the repo.
3. Judge the severity by what a user meets and how easily. High: loses work, puts out light or stops a show in ordinary use, or slows most changes in the area. Med: a real cost. Low: the rest.
4. Judge the proposed fix: is it at the root cause, is it the smallest one that works, what would it break, and which existing test holds it?

Report, per finding: verdict (**confirmed**, **confirmed but overstated**, **refuted** or **unverified**), the severity you'd give, *Ran* or *Read* with the evidence (`file:line`, and the probe's output), anything wrong in the finding's text, and your view of the fix. Reply with one line per finding, then the report path.
