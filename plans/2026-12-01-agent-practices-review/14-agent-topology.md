# 14. Batch fan-out vs long-lived agents

**Status:** Review, no decisions yet   **Last verified against:** `d37a9449` (master, 4 commits past `0bb4814d`)
**Verdict:** ADAPT   **Confidence:** High   **Effort if done:** S (≤ half a day)
**In one line:** Keep fanning out reviews and file-disjoint lanes that test every commit. Drop "no builds while scaffolding". Give integration, profiling, flaky tests and the REPL to one agent. Write it down; today only as-built notes record it.

## 1. The idea, for this repo

There is no big family of similar files to scaffold: 8 effect namespaces, 8 presets, 19 CSS files and 53 UI test namespaces. The dev loop has no compile step to skip, so the tests are the build. A focused namespace run is cheap. The full UI suite is not: about 17 min locally (`plans/2026-11-13-keyboard-focus-window-lifecycle/03-phase3-key-handling.md:253`) and 72 min on macOS CI (`.github/workflows/build-and-test.yml:71-76`). So split work by whether it shares files, state, the REPL or a quiet machine.

## 2. What already exists (file:line)

- **Read-only fan-out, written down.** `.opencode/commands/review-plan.md:17` starts six background reviewers, and line 40 merges shared themes into one fix. `.agents/skills/next-plan/SKILL.md:18` runs explore subagents in parallel.
- **Full suites last.** `.agents/skills/targeted-ui-testing/SKILL.md:14-39,47`. `^:timing` tests are kept out of `:test` (`deps.edn:126-127`).
- **Implementation fan-out, not written down.** `.github/copilot-instructions.md` never mentions worktrees, lanes or integration (grep). Only as-built notes record it:
  - a worktree per phase, `git merge-tree --write-tree` trial merges, suites run on the merged tree (`plans/2026-11-19-zones/06-phase-z4-zones-maps-targets.md:665`, `08-phase-z6-step-grid.md:386`);
  - the deleted reactivity plan: "Implement by outcome rather than opening 38 competing changes to the same few namespaces"; "Keep one owner for open work" (`git show fec74df5:plans/2026-11-23-cljfx-reactivity/00-overview.md`, lines 134, 184).

## 3. Evidence of need

From `git log --first-parent` on each integration branch:

| Branch | Lanes | Lane merges | Integration fixes |
|---|---|---|---|
| `reactivity/integration` | 10 | 26 | `c08ca5ab`, `8ea4862f` |
| `followups/integration` | 6 | 14 | `70dfa90b` |
| `shows/integration` | 17 | 17 | `64602fac`, `15d0826f`; `4a020452` at live acceptance |

- **Lanes paid off.** The Shows plan was sized at about 12.5 days (`git show 24542dec^:plans/2026-11-25-timeline-shows/00-overview.md`, line 63). Its 17 lanes landed 60 commits in about four hours.
- **Lanes tested every step.** These commits touch `test/`: 46 of 60 (Shows), 38 of 41 (follow-ups) and 43 of 46 (reactivity).
- **Failures came where lanes met.**
  - Two lanes added a same-named private helper to one test namespace; the later one silently replaced the other (`c08ca5ab`, `8ea4862f`).
  - A merge dropped an effect registration (`c08ca5ab`).
  - One lane's rule broke another lane's test (`15d0826f`) or lint (`70dfa90b`).
  - Zones trial merges conflicted mostly where both sides added tests at one spot (`03-phase-z1-safety.md:386`, `07-phase-z5-zone-patterns.md:726`), once on rewrapped docstrings (`12-decimate-effect.md:256`).

Fanning out too early or too wide cost something:

- **Work thrown away.** The `shows/s2-migration` lane was reverted 40 minutes after merging, once the user dropped backward compatibility (`354f98b1`, 819 lines removed).
- **Machine load.** Output runtime Phase 4 ran at load 12–48 (`plans/2026-11-16-output-runtime/04-phase4-engine-ownership.md:214`). A unit run had 17 load-caused timing failures (`04-phase4-clipboard.md:459`). A perf comparison at load 2–6 was "inside the run-to-run noise" (`plans/2026-11-19-output-drivers/02-phases.md:121`). `uptime` during this review: 19 on 8 cores.
- **Worktrees.** Worktrees in the temp folder were wiped (`08-phase-z6-step-grid.md:304`). 15 of the 20 registered worktrees hold branches already merged into `master`.

Read-only fan-out worked. The 2026-11-07 reviewers overlapped on seven themes (`plans/2026-11-07-improvement-review/00-overview.md:49-86`), but I found no contradictions; two flagged a shared owner themselves (`03-animation-effects.md:169`, `04-output-pipeline.md:412`). The live-UX research counted overlap as agreement (`plans/2026-11-21-live-performance-ux/README.md:12`). The bad case was ungrounded batch output: sub-agent plans pressed into one template (`07-old-plans-audit.md:246`).

Checked by running: git counts, `ls`, `uptime`, `sysctl`. The rest is from reading.

## 4. Cost and risks here

- **One laptop** with 8 cores and 16 GB. Every focused run starts a JVM with JavaFX. A full UI suite per lane costs about 17 minutes and slows the rest.
- **One REPL.** The user's app REPL holds live state. Plorer says to ask before remounting a shared REPL (`.agents/skills/plorer/SKILL.md:37`), and profiling runs inside it (`docs/PROFILING.md:3-14`).
- **Clean merges that aren't.** A second `defn-` with the same name merges without a conflict and wins at load. `.clj-kondo/config.edn` leaves `:redefined-var` at kondo's default, a warning (per its docs; not run). CI fails only on errors (`build-and-test.yml:64`).

## 5. Recommendation

1. **Read-only work** (reviews, research, plan surveys): fan out freely. Keep `review-plan.md`.
2. **Implementation:**
   - Fan out only after the plan's open decisions are answered.
   - Split lanes by the files and interfaces they own. The reactivity lane table is the template.
   - Each lane runs its focused tests on every commit, never the full UI suite.
3. **Integration:** one owner merges, fixes, and runs the full unit and UI suites once on the merged tree. `^:timing` tests and perf numbers wait until no lane is running.
4. **One long-lived agent, alone on the machine,** for:
   - profiling;
   - flaky or timing tests (like H3's 1,000-run check, `09eaed07`);
   - live acceptance with plorer;
   - a phase whose steps share one function or state shape.
5. **Hygiene:**
   - name new test helpers uniquely per lane;
   - set `:redefined-var` to `:error`;
   - keep worktrees out of `T/`, and remove them after the merge.

**Where:** about 12 lines under "Parallel agents" in `.github/copilot-instructions.md`, plus an optional "Lanes and merge order" section in the planning-guide template (`.agents/rules/planning-guide.md:32-54`).

## 6. Overlaps

- 12 (fast classifiers): the "quick" explore subagents in `next-plan`.
- Principles on worktrees, test speed or instruction files: items 3 and 5.
