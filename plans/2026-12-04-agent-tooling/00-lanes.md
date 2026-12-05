# Agent tooling: build lanes

**Status:** Building (2026-12-04). The owner approved all eleven plans in this folder, taking each plan's ★ recommendation. Integration branch: `agent-tooling/integration`. The integrator merges the lanes, runs the full suites once, and lands on master.

This file is the shared brief for every lane. Read it, AGENTS.md, and your lane's plans in this folder.

## Owner decisions (2026-12-04)

- **Standing approval** (skills Q1): once a plan is approved, agents run its phases, merge, push and clean up without asking. **Yes.**
- **Old saved shows** (skills Q2): tier-2 plans may assume old saved shows needn't open; add-ons still get asked. **Yes.**
- **CI on the integration branch** (integrate Q1): the gate's unit, UI and dev-mode suites run in CI on the integration branch via `gh workflow run --ref`. The 200-seed sweeps, timing tests and contact sheets stay local. **Yes.**
- **Headless locally** (quick-wins Q1): `:test` and `:test-integration` get CI's headless flags. **Yes.**
- **Clipboard fixture** (quick-wins Q2): **build it**, because UI tests can be watched in real windows.
- **cljfx 1.10.6 → 1.10.366** (test-output): **yes, tried and reverted.** CI's dev-mode inspector step failed on it: cljfx.dev's `inspector-component-view` throws "Unable to convert: class cljfx.lifecycle.DynamicComponent to Object[]" (run 47457576252, Linux 1/4). `io.github.cljfx/dev` 1.10.6.44, its newest release, fails the same way locally. Retry once a cljfx.dev release supports cljfx 1.10.36x; until then the coerce.clj reflection warning stays and so do the skills' notes about it.
- **Bad BPM** (bug-classes Q1): fix it **when a show is opened**, in `persistent.clj`'s load path.
- **Finite helpers** (bug-classes Q2): **don't consolidate.** No finding came from two helpers disagreeing, and the safety-stage helpers stay untouched.
- **The sweep** (bug-classes Q3): it tries **every bad value** (about 4.2 s).
- **Prune** (lanes-status): `--prune` also deletes **remote** branches already merged into `origin/master`. `debug-output/` counts as not disposable, so a worktree holding it is skipped.
- **Per-test times** (ci-tools Q2): uploaded on **every** CI run.
- **The Docker image** (ci-tools Q1): **keep it**, and keep the recipe in the skill.
- **Agent definitions** (agent-defs): a role **inherits** the parent's model. The shared file for a batch is **committed under `plans/`**, as this one is.
- **Parallel lanes** (machine-load Q1): no lane cap; the full-suite rule is enough. `jvm-slot.sh` stays a personal tool outside the repo.
- **Lane worktree root** (lane-setup Q2): `../laser-idn-worktrees/`.
- **Machine-side items** are the integrator's job, not a lane's: the credential wrapper, `~/.zshrc` `setopt nonomatch`, and `~/.config/opencode/AGENTS.md`.

## Interface resolutions between plans

- **Lane facts:** there is **no `.lane.env`** (lane-setup decided). `scripts/lanes` gets the base from the branch's first reflog entry and the plan from the branch slug, as lane-setup §interface says.
- **Test runner hooks:** test-output, ci-tools (per-test times) and machine-load (`Machine:` line) all change `test/laser_show/test_runner.clj`, so they are **one lane** sharing one report hook.
- **No summariser:** test-output builds none, so `scripts/ci-failures` does its own parsing of the clojure.test output it gets from CI logs.
- **No `scripts/test`, `scripts/integrate`, `scripts/lane`, `scripts/linux-test`, `scripts/stalled` or `dup_defs`:** plans that mention them dropped them. Don't build them.
- **The frame-copying plan's `-J` line** (quick-wins, `plans/2026-12-04-frame-copying/00-overview.md:394`) is **skipped**: the owner has uncommitted edits to that file.

## Lanes

| Lane | Branch | Plans | Owns (only this lane edits these) |
|---|---|---|---|
| A sweep | `agent-tooling/a-sweep` | bug-classes | `src/laser_show/services/show_clock.clj`, `src/laser_show/state/persistent.clj` (BPM at open), NEW `test/laser_show/services/open_sweep_test.clj`, `test/laser_show/ui_test/cue_chain_list_test.clj`, and any other src/test file the sweep's fixes need, except lane B's files |
| B runner | `agent-tooling/b-runner` | test-output, machine-load, ci-tools (runner times and CI artifact), quick-wins (headless flags, clipboard fixture) | `deps.edn`, `resources/logback.xml`, NEW `test-resources/logback-test.xml`, `test/laser_show/test_runner.clj` (+ its tests), `test/laser_show/logging_test.clj`, `test/laser_show/animation/effects_test.clj`, `test/laser_show/backend/streaming_engine_test.clj`, NEW `test/laser_show/test_support/machine.clj`, `test/laser_show/routing/scale_timing_test.clj`, `test/laser_show/common/timing_test.clj`, the fake-bind messages (`input/devices_test`, `input/djlink_test`, `output/lsps_receiver`), `test/laser_show/ui_test/fixtures.clj`, the clipboard tests, `.github/workflows/build-and-test.yml` (times artifact; `workflow_dispatch` so the gate can run on a branch) |
| C scripts | `agent-tooling/c-scripts` | lanes-status, ci-tools (`ci-failures`) | NEW `scripts/lanes`, NEW `scripts/lanes_test.sh`, NEW `scripts/ci-failures`. If CI should run `lanes_test.sh`, put the workflow lines you want in your report; lane B owns the workflow. |
| D docs | `agent-tooling/d-docs` | skills, agent-defs, lane-setup, integrate, and every plan's AGENTS.md, skill and doc lines | `AGENTS.md`, `.agents/rules/planning-guide.md`, `.agents/skills/**` (next-plan, NEW review-plan skill from the command, NEW integrate skill, app-repl, targeted-ui-testing "Red CI"), NEW `.opencode/agent/reviewer.md` and `lane.md`, `.opencode/commands/*`, `test/laser_show/docs_test.clj`, `docs/MACOS_SETUP.md` |

Lane D writes the AGENTS.md lines for **all** plans: bug-classes' "Bad values" line, test-output's line, machine-load's four edits, quick-wins' two lines, ci-tools' Merging line, integrate's lines 113 and 119, lanes-status' two lines, lane-setup's two, agent-defs' three, and skills' five. It describes the scripts and flags as the plans specify them. AGENTS.md stays an index of one line per rule, so merge overlapping lines rather than stacking them. Check that `laser-show.docs-test` passes, since it checks AGENTS.md's paths and skills.

## Rules for every lane

- Work only in your worktree, `../laser-idn-worktrees/agent-tooling-<lane>`, on your branch. Edit only the files your lane owns. If you need a change in another lane's file, say so in your report.
- Test first where the plan names a test. Commit after each step, with the plan's tests named in the message.
- **Focused tests only**: your namespaces, plus kondo on whole `src test` and the reflection check if you touched src. Never the full unit or UI suite, a 200-seed sweep, timing tests or benchmarks. The integrator runs those once.
- No push, no merge, no rebase, no branch deletion.
- AGENTS.md rules apply: comments say why, a type hint on all interop in the hinted dirs, kondo is clean at warning level, and the safety stage is off limits.
- Report in 300 words or fewer: what you built (with commits), the tests you ran and their results, any deviations from the plan, and anything the integrator must do.
