# 06 · Docs, plans and tooling debt

**Status:** Review (2026-12-13)   **Read at:** `801b24f4` (worktree `tech-debt-review`, branch `tech-debt-review/review`)

## 1. Summary

The scripted doc checks are green: `laser-show.docs-test` passed 5/5, and `plans_check.clj` printed 0 warnings (both run at `801b24f4`). AGENTS.md's directory table matches `ls src/laser_show` (it now has a `dmx/` row), and the `.claude/skills` symlink, the `.opencode` agents and AGENTS.md agree on the test-running rules. The debt is in what the scripts can't see. `plans/` holds 20 MB, including 7 accumulated "Review" folders and several plans that are done or mostly done but not deleted. Three tooling deletions the 12-03 and 12-07 reviews proposed (decision 31 and Q7) are still open: `prompts/`, `ai-code-review.yml` and `linux-install.sh`. There are dead `deps.edn` keys and aliases, unpinned "agent practices" citations to a deleted plan, and 10 unmerged remote branches.

## 2. Findings

1. **Unpinned citations to the deleted agent-practices plan.** `test-resources/reflection-baseline.edn:2` ("agent practices 04 §5"), `src/laser_show/animation/test_pattern.clj:27` ("agent practices 20 §5.3") and `test/laser_show/output/recording_driver_keep_test.clj:2` ("agent practices 10 §5.3") cite a plan that no longer exists, with no `plans/…@sha`. The docs test only catches `plans/` paths, so prose names like these get past it (`test/laser_show/idn/reference_test.clj:22` shows the pinned form). A reader can't find the rationale. **Med.** Verified with grep. `test_pattern.clj` is a safety-stage file, so a docstring-only edit there still needs care. Propose it; don't touch it without the owner.
2. **The reflection baseline's header is stale.** `test-resources/reflection-baseline.edn:5-6` lists the output path without `dmx/`, but `test/laser_show/reflection_check.clj:13` and `AGENTS.md:110` include it. **Low.** Verified by reading.
3. **`prompts/` is still there: 12-07 Q7 and 12-03 decision 31 are open.** That is `prompts/refactor-clojure-file.md` (122 lines; its "Bad/Good" examples use `;;` comments, against AGENTS' no-comments rule), `prompts/review-code.md` (10 lines, an informal one-off), `prompts/scripts/refactor_clojure.py` plus `requirements.txt` (a Bedrock script), and the 796-line Calva prompt. **Med.** They contradict the harness, and `/doc-audit` step 2.2 has to read them every time.
4. **The orphaned PR workflow.** `.github/workflows/ai-code-review.yml:3-5` runs on `pull_request`, and AGENTS.md says "no PRs". The workflow is dead, and it needs a secret. **Low.** Status: open since 12-03 (06 #15, decision 31).
5. **`linux-install.sh` is still at the repo root.** It is listed for deletion in decision 31 and duplicates `docs/LINUX_SETUP.md`. **Low.** Open.
6. **Dead `deps.edn` keys and aliases.** `deps.edn:4` `:java-src-paths ["java"]` (not a tools.deps key); `deps.edn:92` `hawk/hawk`; `:exec-fn` at `:216` and `:243`; and the `:test-all` alias at `:222`, which no doc, skill, script or workflow uses (verified by grep). 12-07 05 F6/F7 flagged these, and they are still open. **Low–Med.** Dead config misleads agents choosing an alias.
7. **`docs/CLJFX_STATE_MANAGEMENT.md` is 792 lines, mostly a generic tutorial.** 12-07 Q8 found that its async patterns write state from futures, which AGENTS forbids. AGENTS.md points agents at it as the state doc. **Med.** It is the most-linked state doc and it teaches a banned pattern. Status: open. Keep the `#reactive-state-in-this-app` anchor.
8. **Done or mostly-done plans not deleted (planning guide rule 11, `.agents/rules/planning-guide.md:45`):**
   - `plans/2026-12-03-zones-revisions.md@5ad5a88d`: "In progress" since `426648c2`, last touched `d3831f7d` (12-11). Check it against git, then mark it done or narrow it.
   - `plans/2026-12-04-default-project.md@94b9a40d`: phases 1–2 are on master; `default-project/p3` is unmerged.
   - `plans/2026-12-04-frame-copying/`: phases 1–5 merged; 6–8 "Future", waiting on Q7–Q9.
   - `plans/2026-12-02-performance-recording/`: most phases merged; it already points to its deleted phase docs by sha.
   - **7 "Review" folders**: 12-03 improvement, 12-03 ux, 12-04 tech-debt, 12-07 consolidation (52 files, 5,167 lines, mostly as-built, verify and brief docs), 12-12 halve, 12-12 simple-ux, 12-13 alpha-readiness. Each later review re-reconciles the earlier ones, and nothing retires them.

   **Med.** `plans/` is 20 MB (15 MB of it PNGs). Stale plans cost every `next-plan` and `review-plan` run context, and they mislead it.
9. **The 11-19 plan lists a deleted doc.** `plans/2026-11-19-zones-needs/00-README.md@5ad5a88d:28` still lists `07-plan.md`. 12-07 flagged it, and it is still open. The Status words "Draft" and "Design" in the 11-19 and 11-21 entry docs are ✗ in `plans_check` (off-format), with no warning because the check isn't strict (12-03 decision 26 is still pending). **Low.**
10. **`plans_check` shows the wrong status for one plan.** It prints `2026-12-04-param-automation` as "Review", but its header (`00-overview.md:3`) says "In progress". The script probably reads the first matching doc rather than the entry doc. **Low.** Verified by running it; I didn't root-cause it in `plans_check.clj`.
11. **10 unmerged remote branches, 10 of them under names no plan's slug matches.** These are `alpha-readiness/review`, `alpha/integration`, `consolidation-status/review`, `cue-browser/p1`, `p2` and `plan`, `journey-tests/plan`, `license-exception/notices`, `ui-gallery/tool` and `workspace-hygiene/review` (`plans_check` output). Others hang off review plans: `halve-review/*` ×4, `real-peers/*` ×3, `param-automation/p4-integration` and `ui-ux-review/review`. **Med.** These could be lost work, or junk; `scripts/lanes` should triage them.
12. **Fixed since the prior reviews:**
    - The docs test now runs on docs-only pushes (`.github/workflows/commit-trailers.yml:142-143`; 12-03 06 #7).
    - `experiments/` is gone (12-03 06 #15).
    - The `:probe` alias exists and is documented (12-03 0.10).
    - `plans/2026-11-07-improvement-review/` is deleted.
    - AGENTS' directory table includes `dmx/`.

## 3. Proposed improvements

**Quick wins (S, low risk; docs and config only)**
- **Q1. Pin the citations (#1, #2).** Replace "agent practices NN §x" with `plans/2026-12-01-agent-practices-review/<file>@<sha>`, found with `git log --diff-filter=D`. Add `dmx` to the baseline header. The `test_pattern.clj` docstring needs the owner's OK, or a `Safety-reviewed:` trailer, because it's a safety-stage file.
- **Q2. Delete the orphaned tooling (#3, #4, #5),** per decision 31 and Q7(a): `prompts/refactor-clojure-file.md`, `prompts/review-code.md`, `prompts/scripts/`, `.github/workflows/ai-code-review.yml` and `linux-install.sh`. Keep the Calva prompt only if the owner still uses it, then drop `prompts/**` from `paths-ignore` if the folder goes.
- **Q3. `deps.edn` cleanup (#6).** Drop `:java-src-paths`, `hawk`, the `:exec-fn`/`:exec-args` pairs and `:test-all`. Check by running kondo and one `:test -n` namespace.
- **Q4.** Fix the 11-19 README row (#9).

**Medium (M)**
- **M1. Retire plans (#8).** For each done plan, run `clj -M .agents/skills/next-plan/plan_links.clj <folder>`, then delete it. Fold the 12-03, 12-04 and 12-07 reviews into this 12-13 review's reconciliation, then delete them. Narrow frame-copying and performance-recording to their open phases. Check by running `docs-test` and `plans_check`.
- **M2. Cut `CLJFX_STATE_MANAGEMENT.md` to its app rules (#7),** about −650 lines, keeping the anchor. Check with `docs-test`. **Done** (2026-12-29, branch `docs-diet`).
- **M3. Triage the branches (#11)** with `scripts/lanes`. The owner decides on each unmerged one; then `--prune`.

**Larger (M–L)**
- **L1. Make `plans_check` stricter.** Fix the status-source bug (#10), add `--strict` for the status words (decision 26), and add a check for prose citations of deleted plans (#1). Run `scripts/callgraph_test.clj`-style tests for the script.
- **L2. A size budget for `plans/`.** For example, `plans_check` warns when a folder is over N files or over 1 MB of PNGs, and on a "Review" folder older than the newest review that reconciles it.

## 4. Order and dependencies

1. Do Q1–Q4 first: there's no code risk. Q1's safety-file line needs the owner.
2. M1 next. It depends on this 12-13 review's reconciliation of the 12-03 and 12-07 findings, which the other area reports provide. Delete those folders only after the overview cites them by sha.
3. M3 needs the owner's answers; it is independent of the rest.
4. M2 is independent.
5. L1 comes after M1, so the strict mode starts from a clean `plans/`.

What I ran: `plans_check.clj`, and `clj -M:mac-arm:test -n laser-show.docs-test` (5 tests, 0 failures). Everything else I checked by grep or by reading.
