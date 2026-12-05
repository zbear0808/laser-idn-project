# Integration ritual (T7)

**Status:** Proposed (tier 1: instructions only; waiting on the owner's Q1)   **Last verified against:** `6cc63379` (master)
**Related findings:** ~/oc-history-analysis/FINDINGS.md T7

## Problem and evidence
Data: the opencode DB (read-only), the `out/` transcripts, `gh run list`, and this repo's history. The scans are in `~/oc-history-analysis/proto/integrate/` (`gates.py`, `pushes.py`, `dupruns.py`).

- **Volume.** 294 `git merge` calls in 44 sessions: 243 by top-level integrators, 188 of them `--no-ff`, 26 merging master into a branch. 33 integrations landed on master (first-parent merges) since 11-11, 16 of them since 11-28. It is still happening: three landings on 12-04.
- **"The full suites" means something different to each integrator.** ses_dcc0dcce2ffe (12-02) ran 9 steps one after another into hand-made `$TMPDIR/fin-*.log` files. It took kondo 11 s, reflection 8 s, unit 168 s, CI's three dev-mode steps 72 s, integration 2 s, walk200 646 s, and then the UI suite. The owner stopped that run: "let's just merge our changes since we checked locally". ses_dc0d00f93ffe (12-04) ran 5 steps into `debug-output/integ/`. ses_ded66f44fffe (11-25) ran 2. AGENTS.md:113 and :119 just say "the full suites" and never list them.
- **Time.** Since 11-23 there were 36 full-UI gate runs in integrator sessions: 16 h of wall clock, median 19 min, p90 44 min. One took an hour (ded66f44: "Did the headless ui test get stuck?"). At low load on 12-04 it takes 12–16 min.
- **Master moved during the gate.** That happened about 14 times, in 12 sessions. Once the branch was re-merged without a re-test (ded66f44: "I didn't rerun the suites after the second, small merge"). Once the whole gate ran again (dc0d00f93: 72 new commits, 16 min).
- **Running suites side by side made a flake.** dc0d00f93 ran unit and UI together, and `engine-sends-again-before-the-longest-gap-test` failed 9 times (182 ms against a 185 ms floor). Ruling it out took 4 calls and a re-run.
- **What the local gate found.** Real problems came from three places. Kondo and the unit suite caught lane-on-lane breakage after merges: 15 failures at rx-integration 941598a, and the `note` helper collision. The 200-seed sweeps found real bugs: 19 seeds of `takes-walk-test`, dc59d6c3. The full UI suite found about 1 real test fix (tap-reaction, 11-19) in roughly 10 red runs. The rest were flakes, order-dependent tests and timing.
- **What the local gate missed.** Of 18 red push runs on master since 11-08, 5 were integration landings since 11-25 that had passed the local gate. 3 of those 5 failed only on Linux or Windows: frame-copying phase 1 (thread-start race), improvement-review (Linux 2/4), ci-speed (Windows 4/4 and Linux 4/4). No local gate runs those platforms.
- **Malformed land commands.** 4 of 84 pushes naming master failed:
  - `git push origin $M:refs/heads/master` (ded66f44): zsh reads `$M:r` as the `:r` modifier, even inside double quotes. Reproduced: `99447455abcefs/heads/master`.
  - `git merge --no-ff -F - <<EOF` twice on 12-04 (dc59d6c3, dc0d00f93). `git merge -F` doesn't read stdin. Reproduced: `could not read file '-'`. It was harmless both times because `; git push` said "Everything up-to-date".
  - Pushes to master go three different ways: a merge in the main checkout, a detached worktree at origin/master, and `git commit-tree` with hand-picked parents.
- **dup_defs.py.** It ran 31 times (df53eba97, df310d92, 11-23..11-26) and found nothing. It was written after a test failure had already shown the one real collision: lanes 10 and 26 both added `(defn- note …)` to `triggers_test.clj`, merge 2a859196. The integrator's kondo call was `--fail-level error … | grep ': error:'`, and that filter hid kondo's `redefined var` warning.

## Current behaviour
- AGENTS.md:113 (Merging) and :119 (Parallel Agents) both describe the ritual in prose: review the diff, merge master in, "runs the full suites once", `merge --no-ff`, push. Neither lists the suites or gives the land commands.
- `.clj-kondo/config.edn:10` has `:redefined-var {:level :error}` (b20ddeda, 12-01). AGENTS.md:121 says so.
- CI (`.github/workflows/build-and-test.yml`) runs on a push to master and on PRs. It runs lint (:74), UI on mac, Windows and Linux, 4 shards each (:120-185; on a push, macOS runs only `:os-specific`), add-ons (:196), the three dev-mode steps (:210-218), reflection (:272), unit (:275), integration (:278) and the JAR start (:302). `workflow_dispatch` (:22) also runs the whole macOS suite (:185's `only` condition). The repo is public, so minutes are free. Recent runs: 4–5 min for a push, about 10 min for dispatch or the nightly run (47388367049, 47021315687). CI does not run walk200, the other 200-seed sweeps, `^:timing` tests or contact sheets.
- No `scripts/` directory and no integrate skill exist on master.

## Prototype and results
`~/oc-history-analysis/proto/integrate/integrate.sh` (103 lines of bash). It has three subcommands:
- `merge <lane>…`: `--no-ff`, stops at a conflict, then kondo at warning level on the .clj files the merge changed.
- `gate`: one suite at a time, logs under `test-results/gate/<sha>/`, a summary, and an origin/master check at the end. A move counts as docs-only by CI's `paths-ignore`.
- `land`: refuses without a green gate for HEAD's sha and with origin/master as an ancestor. Then it merges in a throwaway worktree and pushes `HEAD:refs/heads/master`.

It was replayed on detached worktrees under `proto/integrate/` (since removed). Only kondo and reflection really ran, through jvm-slot.sh; the other suites were stubbed.

| Replay | What it did |
|---|---|
| rx-integration (2a859196^1 + lane a0cd5899) | It stopped at the same conflict in `triggers_test.clj` the integrator hit. After the integrator's resolution, kondo flagged `redefined var …/note` and 6 arity errors in 2 s. That replaces dup_defs.py, and the 8 debugging calls the integrator spent. The plain gate kondo line (`--fail-level warning`, 11 s) catches the same thing. |
| frame-copying (70b87435 + p2, p4, p3; master moved to 31ba1f0d during the stubbed UI step) | It stopped at the same 3 scorecard conflicts. The gate reported "gained 72 commits with code changes: merge it in and gate again", and `land` refused. After the re-merge, gate green, `land --dry-run` printed 4 commands. |
| Bug found in the prototype itself | On a detached HEAD, `land` built `git merge … ""`, an empty branch name, on the push path. A git wrapper brings its own failure modes. |

**Calls saved.** The frame-copying integration took 46 calls from worktree add to push. The script would replace about 8–10 of them: launching the gate and reading its results (3 → 1), the flake hunt (4), and the land (3, one of which failed). The other ~36 are judgment: 8 conflict resolution, 13 review fixes, 6 plan notes, the owner question. It doesn't shorten the 12–45 min gate itself.

## Critique and bloat check
- A 100–150-line bash wrapper around merge and push saves about 20 % of an integration's calls. It adds the riskiest moving part in the repo, the one that pushes master, and its first replay found its own bug.
- Each failure it would prevent has a one-line fix: kondo at warning level; never two suites at once (T6); write the merge message to a file; `HEAD:refs/heads/master` and `${sha}`. A checklist the integrator follows covers all four.
- The real costs are the 16 h of local UI-suite waits and the Linux-only red landings. A script can't fix either. CI on the branch fixes both: about 10 min, 3 OSes, the machine left free.
- dup_defs: not needed. Kondo already errors on `:redefined-var`.
- Logs in `$TMPDIR` and hand greps: T5's runner fixes them for the local-only steps. With CI as the gate, most logs live in CI and T8's `ci-failures` reads them.

## Verdict
**Build smaller: no script.** Add one checklist skill, and edit two AGENTS.md lines. If the owner agrees (Q1), the gate's UI, unit and dev-mode suites move from the local machine to CI on the integration branch. Local runs keep only what CI doesn't do.

## Final plan
Files: `.agents/skills/integrate/SKILL.md` (**NEW**, about 45 lines) and `AGENTS.md` (2 lines changed, 1 added). No code, no tests.

1. **NEW skill `integrate`**, with these sections:
   - **Where:** an integration worktree on `<slug>/integration`, never the main checkout (it may hold the owner's uncommitted work).
   - **Per lane:** `git merge --no-ff <lane>`. Resolve any conflict and commit. Then `clj -M:kondo --lint src test --parallel --fail-level warning`: the whole tree at warning level, never `| grep error`. Then the lane area's focused tests. Kondo's `:redefined-var` is how same-named helpers show up.
   - **The gate (one list):**
     - (a) If Q1 is yes: push the branch, `gh workflow run build-and-test.yml --ref <branch>`, then `scripts/ci-failures <sha> --watch` (T8).
     - (b) Otherwise, locally, one suite at a time: kondo, reflection, unit, the three dev-mode commands copied from build-and-test.yml:210-218, add-ons, integration, then UI.
     - Always local, under T6's machine lock:
       - `OUTPUT_WALK_SEEDS=200 … output-runtime-walk-test` when the diff touches the output lifecycle (AGENTS.md Testing);
       - `<AREA>_FUZZ_SEEDS=200` for each walk whose area the diff touches;
       - a contact sheet for frame changes;
       - `:test-timing` only when no lane runs.
     - Each local run goes through T5's runner, so the logs land in `test-results/`.
   - **Master moved:**
     - Before landing: `git fetch` and `git rev-list --count HEAD..origin/master`. If that isn't 0, merge master in.
     - If any new commit touches code (anything outside CI's `paths-ignore`, build-and-test.yml:8-14), gate again. If they're docs-only, don't.
   - **Land, exactly:**
     - Write the message to a file (`git merge -F -` doesn't read stdin).
     - `git worktree add --detach ../land-<sha> origin/master`
     - `git -C ../land-<sha> merge --no-ff -F <file> <sha>`
     - `git -C ../land-<sha> push origin HEAD:refs/heads/master`
     - `git worktree remove ../land-<sha>`
     - In zsh, write `${var}:` and never `$var:`. `:r`, `:h` and `:t` are modifiers, even inside quotes.
   - **After:** CI on the push (T8 `ci-failures latest --watch`), then cleanup (T2 `scripts/lanes --prune`).
2. **AGENTS.md:113:** end the Merging sentence with "…runs the gate (`integrate` skill) on that tree. Then they land it as the skill says and push."
3. **AGENTS.md:119:** replace "…and runs the full unit and UI suites once on the merged tree" with "…and runs the gate once on the merged tree (`integrate` skill)". Add `integrate` to Skills and Commands.

**Acceptance.** These are doc checks, since no code changes:
- `laser-show.docs-test` passes; it checks the docs' commands and paths.
- On the next real integration, the transcript shows no dup_defs, no `fin-*`/`$TMPDIR` gate logs, no failed push, and no suites running side by side.
- With Q1 yes: no Linux-only red run after a landing for 2 weeks.

## Alternatives considered
- **`scripts/integrate` (prototyped):** rejected for the reasons above. Revisit if integrators still mistype the land after the skill exists.
- **Keep `dup_defs.py`, or a kondo hook:** not needed; `:redefined-var` is an error.
- **PRs back as the gate:** the owner dropped them on 12-02 ("We don't need PRs, you can just merge into main"). `workflow_dispatch` gets the same CI run without a PR.
- **Local shards of the UI suite:** shorter waits but more load (T6). CI does the same work off the machine.
- **`commit-trailers.yml` on dispatch:** skipped. The trailer check runs on the push to master anyway, and the integrator ran it by hand only once (dcc0dcce).

## Interfaces with other topics
- **T5 test-output:** the runner that tees each local gate step's log under `test-results/` and prints the FAIL/ERROR blocks, the Ran line and the exit status. The skill calls it; T7 doesn't plan it.
- **T6 machine-load:** the lock or quiet gate for the 200-seed sweeps, timing tests and any local suite, and the "never two suites at once" rule.
- **T8 ci-tools:** `scripts/ci-failures <sha|latest> --watch`, for the branch run (Q1) and the post-push run.
- **T2 lanes-status:** `scripts/lanes --prune` after the land.
- **T11 skills:** the standing-approval line covers "merge and push"; this skill covers how.

## Questions for the owner
- **Q1.** Should the gate's unit, UI and dev-mode suites run in CI on the integration branch (`gh workflow run --ref`, about 10 min, mac, Windows and Linux) instead of on this machine (12–45 min, mac only)?
  - **Yes:** saves the local runs (16 h in the last 11 days) and would have caught 3 of the last 5 red landings. Changes AGENTS.md's "runs the full suites" to "CI on the branch".
  - **No:** the skill keeps the local list (b).
