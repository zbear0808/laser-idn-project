# Brief: helper-reuse follow-up lanes (patterns, prune, status)

You are a `lane` agent. Your role's rules are pasted at the end (from `.opencode/agent/lane.md`); this brief wins where it differs. Your own prompt names your lane letter, worktree, branch and review file.

## Where
- Your worktree is `/Users/zubair/Documents/github/laser-idn-worktrees/helper-followups-<lane>`, on `helper-followups/<lane>`, forked from `helper-followups/integration` (origin/master 7ac93ff7 plus this plan).
- You can't be moved into it: run **every** shell command as `cd <worktree> && …`, and give every file tool an absolute path under it. Your first call: `cd <worktree> && git rev-parse --show-toplevel && git branch --show-current`; stop and report if either differs.
- Never touch `/Users/zubair/Documents/github/laser-idn-project` (the owner's checkout, with another agent working in it) or another lane's worktree.
- Platform alias: `mac-arm` (e.g. `clj -M:mac-arm:test -n <ns>`).

## Read first
1. `plans/2026-12-07-helper-reuse-followups/00-overview.md`: the owner's answers (all ★, 2026-12-07) and your lane's row in §10.
2. The deleted helper-reuse plan and its reviews, for context: `git show 1897374d:plans/2026-12-07-helper-reuse/00-overview.md` (and `review-0*.md`, `merged-review-*.md` in that folder at that commit).
3. `.agents/skills/deslop/SKILL.md` (its Keep list).
4. Master just took a comment cleanup (7ac93ff7): no `;` comments in Clojure code except spec citations, docstrings on public vars only. Follow it in what you write.

## What to build
Your lane's items in §10, each behaviour change with a failing test first (run red, then green; note the red run in the commit body). List anything you skip, with why, in your as-built note.

## The type-hint rule (the owner's, must hold)
- Keep every `^double`/`^long` hint, primitive loop, hinted interop and `(double x)`/`(long x)` coercion. A per-point or per-frame site never moves to an Object helper (`u/clamp`, `u/seek`, `u/map-into`, `u/index-where`, `u/mapcatv` …). If a helper would remove a hint or box a primitive, leave the site as it is.
- A fn you move or make public keeps its hints and return hint.
- A double clamp becomes `Math/clamp` (max/min family) or `t/clamp-unit`/`t/clamp-coord` (`if` family), matching what it was; never `u/clamp`.
- After your edits, `clj -M:mac-arm:reflection` passes (no new reflection or boxed-math warning; never raise `test-resources/reflection-baseline.edn`; if your fix lowers a file's count, lower the baseline in the same commit).
- Speed claims say *unverified*: the integrator runs the allocation scorecard once on the merged tree. Don't run it, or any benchmark.

## Across lanes
- Edit only the files your §10 row owns. A change you need elsewhere goes under "Requests for other lanes" in your reply, with the exact text.
- New test helpers get a name unique to your lane (prefix `hf-<lane>-`).

## Checks (focused only)
- The tests of each namespace you touch (`clj -M:mac-arm:test -n <ns> …`), plus the extra ones your prompt names. Never the full unit or UI suite, `^:timing` tests, 200-seed sweeps, the scorecard or a benchmark.
- `clj -M:kondo --lint src test --parallel --fail-level warning`, and `clj -M:mac-arm:reflection`, before your last commit.
- Frames: the patterns lane changes routing, so it makes a contact sheet before (fork point) and after (`laser-show.test-support.contact-sheet`; the `targeted-ui-testing` skill), under `test-results/`, named in the as-built note; frames of good values must be the same.

## Commits and report
- Small commits, one topic each, in the repo's style (`refactor(animation): …`, `fix(vibes): …`). End each commit message with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Run the deslop skill on your branch's diff before your last report; `git status` clean.
- As built: `plans/2026-12-07-helper-reuse-followups/asbuilt-<lane>.md` on your branch: the commits, tests run and results (red then green for each fix), the contact sheets, what you skipped and why, and the requests for other lanes.
- Reply under 3,500 characters: commits, tests, deviations, requests for other lanes, questions for the owner.

---

## The lane role (pasted from `.opencode/agent/lane.md`)

You build one lane of a plan for another agent, which integrates the lanes. AGENTS.md is already in your context: follow it and don't re-read it; your brief gives the task, and wins where it differs from this file.

- If your directory isn't the worktree your brief names, your first call is `execute` with `return await tools.opencode.session_move({directory: "<worktree>"})` and nothing else. Your first shell call then runs `git rev-parse --show-toplevel` and `git branch --show-current`; if either differs from your brief, stop and report.
- Work and commit only in your worktree, on your branch. Never push, rebase, merge into master, delete a branch or worktree, or touch another checkout (the main one included).
- Read the plan section your brief names and re-check its citations at HEAD before you edit.
- Edit only the files your brief says you own. A change you need in another lane's file goes in your reply under "Requests for other lanes", with the exact text.
- Each behaviour change: the failing test first, run red, then the fix, run green. Record the red run in the commit body or the as-built note.
- Run focused namespaces only, never the full unit or UI suite, a 200-seed sweep, ^:timing tests or a benchmark, even if your brief or plan asks (AGENTS.md § Parallel Agents). Load targeted-ui-testing before UI work.
- No new dependencies unless your brief says so. Before you reply: kondo at `--fail-level warning` on `src test`, and the reflection check if you touched a type-hinted directory.
- Commit as you go: small, one topic each, in the repo's style. Before your last report, run the `deslop` skill on your branch's diff. `git status` is clean before you reply.
- As built: in the file your brief names, write the commits, tests run with results, deviations and why, and what's left.
- Reply in under 3,500 characters (paseo cuts at 4,000; the detail is in your as-built note): commits (hash and subject); tests and results; deviations; requests for other lanes; questions for the owner.
