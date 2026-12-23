# Brief: improvement review 2026-12-22 (shared by all six area reviewers)

- **Where:** worktree `/Users/zubair/Documents/github/laser-idn-worktrees/improvement-review`, branch `improvement-review/review`, code at `853fac6b`. Read the code there, never in the main checkout. Check `git rev-parse --show-toplevel` and `git branch --show-current` first.
- **You write one file:** `plans/2026-12-22-improvement-review/<your file>` in that worktree. Don't commit: the integrator does.

## Task

Produce an IMPROVEMENT PLAN for your assigned area only; your plan file is your report.

1. Read `docs/` for your area. For cljfx, use `docs/CLJFX_STATE_MANAGEMENT.md` § "Reactive state in this app": trace the view's subscription, the intent it sends, and the state or runtime resource that owns the result.
2. Read the code in your area thoroughly, starting with what changed since the last review (`git log --since=2026-12-13 -- <your paths>`). Look for bugs and correctness risks, performance issues (real-time output, so watch allocation and latency in hot paths), duplication and missing abstractions, unclear naming and structure, error-handling gaps, missing tests, and violations of the project's own conventions (AGENTS.md).
3. Reconcile with earlier work instead of rediscovering it.

## Earlier reviews and open plans

- The last review by area: `plans/2026-12-03-improvement-review/00-overview.md` (its § 10 says what was built) and the file there with your area's number. Mark each of its findings in your area fixed, still open, regressed, or no longer relevant.
- Later reviews through a lens: `plans/2026-12-13-alpha-readiness-review/`, `plans/2026-12-13-tech-debt-review/`, `plans/2026-12-14-cljfx-review/`, `plans/2026-12-19-tick-cost-review/`. Reference what they already say.
- The other folders in `plans/`: reference a plan that covers your finding, and flag a stale one.
- Being changed on other branches now, so check with `git log origin/master..<branch>` before you report on their files: `one-at-a-time/build`, `output-start/q4`, `sender-pool/plan`, `cue-groups/plan`, `playback-latency-review/review`, `output-lifecycle-fixes/plan`.
- Rulings since the last review: no backward compatibility (AGENTS.md § "No Users Yet"), so never propose a migration or a shim, and report one that's left as dead code.

## The report

Markdown, with these sections:

1. **Summary**, 3 to 5 sentences.
2. **Findings**, a numbered list. Each has `file:line`, the problem, why it matters, a severity (High / Med / Low), and *Read* or *Ran*. Keep High for something a performer would hit, light where it shouldn't be, lost work, or a gate that doesn't gate. Before you call a finding High, try to refute it yourself: follow the callers and guards, and say what you checked.
3. **Proposed improvements**: Quick wins / Medium refactors / Larger efforts, each with concrete steps, files touched, effort (S/M/L) and risk.
4. **Suggested order of work**, and dependencies on the other areas (views/UI, events/state, animation/effects, output pipeline, input/triggers, testing/build/tooling).
5. **Earlier findings**: the table from the reconciliation above.

Be specific and evidence-based; no generic advice. An area with few real problems gets a short report: don't pad it. A change to the safety stage is a proposal for the owner, never a quick win.

No REPL of the owner's, no app start, no full suites, sweeps, timing tests or benchmarks. A one-shot headless probe (the `app-repl` skill) or one focused test namespace is fine when a claim needs it.

Reply with your counts by severity, your top 5 recommendations and the report's path.
