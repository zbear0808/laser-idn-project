# Brief: refute the rare-failure audit's cuts

**Tree, role and method** are as in `brief.md` in this folder; read that, the skill it names, and the findings you are given. Code is at `5ee1aba6`. You didn't write these findings: your job is to break them. A cut that is wrong removes the only thing standing between a user and a bug, so the burden is on the cut.

For each finding, try each of these:
1. **A likelier way in.** Another caller, thread, device, OS or user habit that reaches the state. Rerun each "unreachable" proof yourself (`clj -M:callgraph callers '<ns/var>'`, and grep; it works from this worktree's root).
2. **A worse harm.** Follow the code without the guard. Light, a lost show, or a stuck app outranks what the finding says.
3. **Coverage that isn't there.** "Covered by X" must mean that X goes red when the src behaviour breaks. Name the assertion in X that would. A TLA+ invariant checks the model, not the code: it doesn't count alone. A walk counts only if its default seeds, or the nightly's 200, reach the case.
4. **History.** `git log -S` on the test and the guard: was the bug ever seen (CI, a sweep's seed, the owner)?
5. **For a cut both:** the src lines listed go cleanly, and nothing else needs them.

**A mutation is the best evidence for 3.** You may copy the tree (`git archive HEAD | tar x -C <dir>`) to a folder of your own under `/tmp`, remove the guard there, and run the single test namespace said to cover it: `clj -M:mac-arm:test -n <ns>`. One JVM at a time, no UI suites, no sweeps, no `^:timing` tests. Use it where the verdict hangs on it, not for every finding. Never edit src or test in the worktree.

**Verdict per finding, and per test where they differ:** **confirmed**, **milder** (say which verdict instead, and why) or **refuted** (it stays). Say *Read* or *Ran*. Don't rubber-stamp, and don't refute on a theoretical path that is itself as rare as the finding says.

**Report** at `plans/2026-12-23-rare-failure-review/@a00c551b<your file>.md`: a table first (finding, test vars, area's verdict, yours, test lines, src lines, touches light or saved files or a `Safety-reviewed` commit: yes or no), then the reasoning for each one that isn't a plain confirmed. End with totals of what survives. Write only that file; don't commit. Reply with counts, each refuted or milder finding in one line, and the surviving totals.
