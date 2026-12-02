# 19. Two tiers: machinery and agents

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d
**Verdict:** ADAPT   **Confidence:** Medium   **Effort if done:** S (≤ half a day)
**In one line:** Both tiers exist and are the right size. Add no personas; put the machinery in front of the merge into `master`, where agents' own diligence stands in for it today.

Master is now `d37a9449`; its 4 new commits touch no cited file.

## 1. The idea, for this repo
Factory: machinery (kondo, the suites, the fakes, CI) decides whether work is good; agents plan, write and review on top. The test is where agents do by hand what machinery could decide. Product: the real-time path stays deterministic, and anything generative stays outside it.

## 2. What already exists (file:line)
Bottom tier:
- CI: kondo at error level (`.github/workflows/build-and-test.yml:63-64`), the UI suite in 4 shards on each of 3 OSes (`:83-111`), unit, integration and JAR on Linux (`:190-236`).
- Conventions turned into machinery: kondo `:discouraged-var` on every app-state writer (`.clj-kondo/config.edn:11-31`), and a write guard that throws off the event thread (`state/core.clj:140-160`).
- Fakes for hardware: a loopback DAC and a fake Carabiner (`plans/2026-11-25-manual-checks.md:22`, `:100`).

Top tier, shaped by task, not persona: `/review-plan`'s six area reviewers and merger (`.opencode/commands/review-plan.md:17-43`), `next-plan`, the planning guide, `targeted-ui-testing`, `app-repl`, `plorer`, a Gemini PR review (`ai-code-review.yml:3-5`), and 21 worktrees of parallel agents (`git worktree list`, ran).

## 3. Evidence of need
Checked with git and grep (ran):
- **CI is not a gate.** It runs on pushes to `master` and on PRs (`build-and-test.yml:3-17`). At 0bb4814d, none of 108 merges came from a pull request (no "Merge pull request", no "(#N)"; GitHub committed only a README edit and the issue templates). So CI checks each merge after it lands, and the Gemini review has seen none of the merged work.
- **The instructions ask for what the flow can't do.** `.github/copilot-instructions.md:115`: "Ensure the GitHub Actions headless UI test jobs pass" before UI work is complete. The flow gives a branch no run before `master`.
- **Agents stand in for the gate.** `targeted-ui-testing/SKILL.md:34-39`, `:48` has each agent run the full suites locally, and plans record the results by hand: "0 failures" appears 143 times in 21 plan files (e.g. `plans/2026-11-19-output-drivers/02-phases.md:336`). Those runs share one machine with 21 worktrees.
- **Red master went unnoticed.** `plans/2026-11-13-keyboard-focus-window-lifecycle/00-overview.md:24-28`: an invalid workflow ran zero jobs, so "none of the timeline rework … has been checked by CI". `:45`: the 2026-11-22 master runs failed. The macOS runner is about 5× slower than Linux (`build-and-test.yml:71-74`), so its timing failures (`160a4e55`) show only on CI.
- **Not worth mechanizing:** the manual checks need a DAC, a desktop or a Link peer (`manual-checks.md:6`). Picking focused tests is only a dev-loop aid.
- **Personas:** one developer, no handoffs. Chief of staff, triage, community listening and security agents would add nothing the commands and skills don't do.

## 4. Cost and risks here
- A full run takes about 20 min, set by the macOS shards (about 18 min each); the 5-macOS-job limit allows one full run at a time (`build-and-test.yml:71-78`). About ten merges reached master from 2026-11-23 to 12-01 (ran), so that fits.
- 5 tests carry `:flaky-*` tags (grep, ran). As a gate, a flaky test blocks merges and invites re-runs until green.
- A private repo pays extra for macOS minutes. The README links public releases, so probably not.

## 5. Recommendation
1. Merge each integration branch through a PR: `gh pr create --base master`, `gh pr checks --watch`, and merge (locally is fine) only when green. This reuses the `pull_request` trigger, tests the merged result, and gives the Gemini review work. Or add `workflow_dispatch` and run `gh workflow run build-and-test.yml --ref <branch>`. No branch protection or merge queue is needed.
2. Reword `copilot-instructions.md:115` and `targeted-ui-testing/SKILL.md:34-39` to match: focused tests locally, the full matrix on CI before the merge, and a red run gets looked at, not re-run.
3. Drop the persona org chart.

**Product reading: already real.** One `show-clock` thread owns show time and writes app state only through events (`services/show_clock.clj:2-3`, `:36-43`). Engines read no app state (`backend/multi_engine.clj:23`). `src/laser_show/vibes/` has no dispatch, thread, future or `swap!` (grep, ran). Driver threads never make light (`docs/OUTPUT_DRIVERS.md:146`). The rule an AI feature needs is written for plugins: never on the event, FX, show-clock, engine or device threads, under a time budget, acting only through gated events (`plans/2026-11-24-plugins/00-overview.md:29`, PL-4 `:141`, Proposed). The co-pilot only fires existing triggers (`designs/D-co-pilot.md:106`); L's ML separator is prototyped out of process over OSC (`designs/L-music-plays-the-lights.md:68-71`). No sentence covers AI features in general. DEFER it until the first AI or audio-analysis plan, which should cite PL-4.

## 6. Overlaps
- CI and flaky tests: step 1 and the five tags.
- AI code review: whether the Gemini review earns its comments.
- Plans as specs: `next-plan`'s drift check (`SKILL.md:37-42`) could be a script.
- Parallel agents: the 21 worktrees.
