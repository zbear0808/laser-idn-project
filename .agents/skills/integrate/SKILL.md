---
name: integrate
description: Merge a plan's lanes or a finished branch into master. The checklist for the merges, the gate (the unit, UI and dev-mode suites in CI on the integration branch; the sweeps, timing tests and contact sheets locally), master moving during the gate, the exact land and push, and the cleanup after. Use whenever you integrate, land or merge work into master.
---

# Integrate and land

AGENTS.md (Merging, Standing approval) says what an integrator does and that it needs no further ask once the plan is approved; this is how. Do the steps in order, one suite at a time on this machine.

## Where

An integration worktree on `<slug>/integration` (`../laser-idn-worktrees/<slug>-integration`), never the main checkout: it may hold the owner's uncommitted work.

## Start the lanes

Each lane starts in its own worktree, `../laser-idn-worktrees/<slug>-<lane>` on `<slug>/<lane>`; don't brief it to `cd`, and don't move it from outside.
- **With paseo,** from a top-level session (paseo tells only that one when a lane finishes): `create_workspace` with `isolation: worktree`, `mode: branch-off`, `baseBranch` and `branchName` `<slug>/<lane>` (or `isolation: local` and the `path` of a worktree you made with `git worktree add -b`), then `create_agent` with its `workspaceId` and `settings.modeId: "lane"`.
- **As an opencode subagent,** make the worktree with `git worktree add -b`, then start a `lane` agent whose brief names it: its first call moves it there (`session_move`).

## Per lane

1. `git merge --no-ff <lane-branch>`. Resolve any conflict and commit.
2. `clj -M:kondo --lint src test scripts --parallel --fail-level warning`: the whole tree, at warning level, never piped through `grep error`. Two lanes' same-named helpers show up only as kondo's `:redefined-var`.
3. The focused tests of that lane's area.

Then review the whole diff against master and fix what the review finds, yourself or in a fix round to the lane (a `lane` agent). Use `reviewer` agents by area for correctness, plus one `reviewer` across all areas with the `quality-review` skill, since copies span areas. A branch with no lanes gets the `deslop` skill first.

## The gate

Merge master into the branch first (below). Then, on the merged tree:

1. **In CI:** push the branch, then run the whole workflow on it: the unit, integration, add-on, reflection and dev-mode steps, and the UI suite on macOS, Windows and Linux (about 10 min, off this machine):

   ```sh
   git push -u origin <branch>
   gh workflow run build-and-test.yml --ref <branch>
   scripts/ci-failures "$(git rev-parse HEAD)" --watch
   ```

   `scripts/ci-failures` waits for the run, prints each failed job's step and test blocks, and keeps the full logs in `test-results/ci/<run>/`. Exit 0 is green, 1 red. A red run gets looked at, not re-run (the `targeted-ui-testing` skill's Red CI).
2. **Locally, while CI runs,** only what CI doesn't do, one at a time:
   - `OUTPUT_WALK_SEEDS=200 clj -M:<platform>:test -n laser-show.backend.output-runtime-walk-test` when the diff touches the output lifecycle (AGENTS.md Testing), in the background;
   - `<AREA>_FUZZ_SEEDS=200` for each seeded walk whose area the diff touches;
   - a frame contact sheet before and after, for a change to frames;
   - `clj -M:<platform>:test-timing` only when no lane is running; its `Machine:` line must say you're alone.

   Each run prints its short report and a `Log: test-results/logs/<run>.log` line; read that file rather than run again.

## Master moved

Before landing: `git fetch origin`, then `git rev-list --count HEAD..origin/master`. If that isn't 0, merge `origin/master` in. If any new commit touches code (anything outside CI's `paths-ignore` at the top of `.github/workflows/build-and-test.yml`: `plans/`, `docs/`, `prompts/`, `.agents/`, `.opencode/` and Markdown), run the gate again. If they're docs-only, don't.

## Land, exactly

If the plan is done, delete it (planning guide rule 11) as the branch's last commit: a docs-only commit needs no new gate. Write the merge message to a file: `git merge -F -` doesn't read stdin. Carry any `Safety-reviewed:` or `Oracle-change:` trailer the diff needs (AGENTS.md).

```sh
sha=$(git rev-parse HEAD)
git worktree add --detach ../land-${sha} origin/master
git -C ../land-${sha} merge --no-ff -F <message-file> ${sha}
land=$(git -C ../land-${sha} rev-parse HEAD)
git -C ../land-${sha} push origin HEAD:refs/heads/master
git worktree remove ../land-${sha}
```

In zsh write `${var}:`, never `$var:`: `:r`, `:h` and `:t` are modifiers, even inside quotes.

## After

1. `scripts/ci-failures ${land} --watch`. A docs-only land (every file under `paths-ignore`) starts no run, so there is none to check: skip this step. A red run on master gets fixed there before anything else lands.
2. `scripts/lanes --prune <slug>`, read the dry run, then `scripts/lanes --prune --yes <slug>`. It removes merged, clean worktrees and branches (and remote branches merged into `origin/master`) and keeps the rest with a reason. Archive the paseo workspaces it names.
3. End with AGENTS.md's Where it is line.
