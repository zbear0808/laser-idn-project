---
name: integrate
description: Merge a plan's lanes or a finished branch into master. The checklist for the merges, the gate (the trailer check, every suite locally, plus CI's Linux and Windows jobs on the integration branch; macOS CI doesn't block), master moving during the gate, the exact land and push, and the cleanup after. Use whenever you integrate, land or merge work into master.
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

Before the review, print the branch's test and src line counts and its new `deftest`s:

```sh
base=$(git merge-base origin/master HEAD)
git diff -M --shortstat ${base}..HEAD -- test
git diff -M --shortstat ${base}..HEAD -- src
git diff -U0 ${base}..HEAD -- test | grep -E '^(\+\+\+|\+\(deftest)'
```

When the net test lines outgrow the added src lines, the merge message says why in one line (an oracle, a pin, a walk, tests moved). It is a question, never a limit.

Then review the whole diff against master and fix what the review finds, yourself or in a fix round to the lane (a `lane` agent). Use `reviewer` agents by area for correctness, plus one `reviewer` across all areas with the `quality-review` skill, since copies span areas. A branch with no lanes gets the `deslop` skill first. Group the findings by rule before a fix round: one test per rule, not per finding.

## The gate

Merge master into the branch first (below). Then, on the merged tree, all three of these must be green before the land:

1. **The trailers,** first, since they take a second and a missing one can't be added after the land without rewriting master:

   ```sh
   git fetch origin
   scripts/check-trailers origin/master HEAD --message <message-file>
   ```

   It also warns of each formal model behind its code: when the branch caused it, read the change and move the sync commit before the land (`clj -M:tlc`, below).

   Write the land's merge message to `<message-file>` now (Land, exactly). A commit that changes an outside oracle needs an `Oracle-change:` trailer or the check exits 1; one that changes the safety stage or its tests gets a warning without `Safety-reviewed:`, and a warning needs an answer too: add the trailer, if the owner approved the change or AGENTS.md § Safety Stage calls it free. The trailer goes in the last paragraph of the commit's own message, or of the merge message, which speaks for every commit the merge brings in; its reason may wrap.
2. **In CI, Linux and Windows:** push the branch and run the workflow on it. `gh workflow run` can't pick jobs, so the whole workflow runs, macOS too; the gate waits only for the rest (`lint`, `build-and-test`, and the Linux and Windows UI shards: about 10 min, off this machine):

   ```sh
   git push -u origin <branch>
   gh workflow run build-and-test.yml --ref <branch>
   scripts/ci-failures "$(git rev-parse HEAD)" --watch --no-macos
   ```

   `--no-macos` waits for every job but the macOS ones, summarises them, and prints the macOS jobs' state on one line. Exit 0 is green, 1 red. A red run gets looked at, not re-run (the `targeted-ui-testing` skill's Red CI). By hand: `gh run view <id> --json jobs -q '.jobs[] | [.name, .status, .conclusion] | @tsv'`.
3. **Locally, the complete set,** one suite at a time on this machine, while CI runs:
   - kondo as CI runs it: `clj -M:kondo --lint src test scripts --parallel --fail-level warning`, then the same for `dev` and for `.agents/skills`, each in a run of its own;
   - the reflection check: `clj -M:<platform>:reflection`;
   - the unit suite: `clj -M:<platform>:test`;
   - the whole headless UI suite: `clj -M:test-ui:<platform>:test-ui-headless`;
   - the dev-mode suites, as CI's `Run dev-mode` steps in `.github/workflows/build-and-test.yml`, with your platform for `:linux`;
   - `OUTPUT_WALK_SEEDS=200 clj -M:<platform>:test -n laser-show.backend.output-runtime-walk-test` when the diff touches the output lifecycle (AGENTS.md Testing);
   - `<AREA>_FUZZ_SEEDS=200` for each seeded walk whose area the diff touches;
   - `clj -M:tlc .agents/skills/verify-<area>` for each verify skill whose `Covers:` list, or whose own `.tla` or `.cfg` files, the diff touches (CI never runs TLC, and skips `.agents/`). Exit 0 or 1 with the skill's invariant table unchanged by the branch is fine: every result is as recorded. Exit 3 means read every `CHANGED` row against the diff before landing, and a branch that changes a Recorded cell must say why in the commit that does (the replay behind it, the `maintain-formal-verification-skill` skill). Exit 2 stops the land. Check too that the branch moved the sync commit in a commit of its own, after updating the model to the code (`docs/FORMAL_VERIFICATION.md`);
   - a frame contact sheet before and after, for a change to frames;
   - `clj -M:<platform>:test-timing` only when no lane is running; its `Machine:` line must say you're alone.

   Each run prints its short report and a `Log: test-results/logs/<run>.log` line; read that file rather than run again.

**macOS CI doesn't block the land:** don't wait for its jobs. Read the branch run's result after the land (`scripts/ci-failures <run>`); a macOS-only failure gets looked at like any red run, and fixed or tracked (a plan, or a `:flaky-mac` tag with its reason), without holding master.

## Master moved

Before landing: `git fetch origin`, then `git rev-list --count HEAD..origin/master`. If that isn't 0, merge `origin/master` in. If any new commit touches code (anything outside CI's `paths-ignore` at the top of `.github/workflows/build-and-test.yml`: `plans/`, `docs/`, `.agents/`, `.opencode/` and Markdown), run the gate again (the local suites and CI's Linux and Windows jobs). If they're docs-only, run only the trailer check and the docs test (below).

## Land, exactly

If the plan is done, delete it (planning guide rule 11) as the branch's last commit. The merge message is the file the gate's trailer check read: `git merge -F -` doesn't read stdin. It carries any `Safety-reviewed:` or `Oracle-change:` trailer the diff needs and its commits lack (AGENTS.md).

A docs-only commit, the plan's deletion included, needs no new gate, but it can break a link that code or a doc holds. After the last commit, whatever it is, run what CI's Commit trailers workflow runs:

```sh
scripts/check-trailers origin/master HEAD --message <message-file>
clj -M:<platform>:test -n laser-show.docs-test
```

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

1. `scripts/ci-failures ${land} --watch --no-macos`. It reads both of the push's runs, Build and Test and Commit trailers (the trailer check and the docs test), and exits 1 if either is red. A docs-only land (every file under `paths-ignore`) starts only the second, so don't skip this step for one. A red Linux or Windows job on master gets fixed there before anything else lands. Read the macOS jobs later with `scripts/ci-failures ${land}`: a macOS-only red gets looked at, then fixed or tracked (a plan, or a `:flaky-mac` tag with its reason), and other lands go on.
2. `scripts/lanes --prune <slug>`, read the dry run, then `scripts/lanes --prune --yes <slug>`. It removes merged, clean worktrees and branches (and remote branches merged into `origin/master`) and keeps the rest with a reason. Archive the paseo workspaces it names.
3. End with AGENTS.md's Where it is line.
