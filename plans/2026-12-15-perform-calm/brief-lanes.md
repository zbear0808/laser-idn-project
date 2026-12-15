# Lane brief: perform-calm and vibes-calm (batch 1)

Shared by both lanes. Each lane's own brief names its plan, worktree and branch; this file holds what they share.

## Where
| Lane | Worktree | Branch | Base | Plan |
|---|---|---|---|---|
| perform | `../laser-idn-worktrees/perform-calm-all` | `perform-calm/all` | `perform-vibes/plans` | `plans/2026-12-15-perform-calm/00-plan.md` |
| vibes | `../laser-idn-worktrees/vibes-calm-all` | `vibes-calm/all` | `perform-vibes/plans` | `plans/2026-12-15-vibes-calm/00-plan.md` |
The integrator merges both into `perform-vibes/integration`. Nothing goes to master until the owner says so.

## Rules (the `lane` agent's, `.opencode/agent/lane.md`)
- Your first shell call: `git rev-parse --show-toplevel` and `git branch --show-current`. If either isn't your brief's, stop and report.
- Work and commit only in your worktree, on your branch. Never push, rebase, merge, delete a branch or worktree, or touch another checkout (the main one included).
- Re-check your plan's citations at HEAD before you edit.
- Edit only the files and line ranges your plan's §10 says you own. A change you need elsewhere goes in your reply under "Requests for other lanes", with the exact text. The overlaps are named in both plans: `views/tabs/vibes.clj:15,366` are perform's; `vibe_strip.clj` is vibes'; in `subs/vibes.clj`, `css/vibes.clj` and `subs/vibes_test.clj` each lane keeps to its ranges.
- Each behaviour change: the failing test first, run red, then the fix, run green. Record the red run in the commit body or the as-built note.
- Focused namespaces only (`clj -M:mac-arm:test -n <ns>`, `clj -M:test-ui:mac-arm:test-ui-headless -n <ns>` or a name filter). Never the full unit or UI suite, a seed sweep, `^:timing` tests or a benchmark. Load `.agents/skills/targeted-ui-testing/SKILL.md` before UI work.
- Name new test helpers uniquely per lane (prefix `pc-` for perform, `vc-` for vibes) so two lanes' private helpers can't collide.
- Look at the gallery before and after: `clj -M:mac-arm:dev:test-ui-headless:ui-gallery` (headless, a couple of minutes), the PNGs in your worktree's `debug-output/ui-gallery/`. Name the screens you checked in the as-built note.
- No new dependencies. Before you reply: `clj -M:kondo --lint src test scripts --parallel --fail-level warning` and `clj -M:mac-arm:reflection` (never raise `test-resources/reflection-baseline.edn`).
- AGENTS.md's conventions hold: no comments; docstrings only on public vars; no `or` defaults; colours through `laser-show.css.core`; event maps, not closures that capture state.
- Commit as you go, small, one topic each, in the repo's style (`feat(perform): …`, `refactor(vibes): …`, `test(…)`). Run the `deslop` skill on your branch's diff before your last report. `git status` clean before you reply.
- As built: in your plan's "As built" section (commit it on your branch): commits, tests run with results, the gallery screens checked, deviations and why, what's left.
- Reply in under 3,500 characters: commits (hash and subject); tests and results; deviations; requests for other lanes; questions for the owner.
