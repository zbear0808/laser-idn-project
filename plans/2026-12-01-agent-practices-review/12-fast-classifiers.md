# 12. Fast classifier models

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d
**Verdict:** DROP   **Confidence:** High   **Effort if done:** S (only the optional clean-up in §5)
**In one line:** No dev loop here makes enough small decisions to need a cheap model. The decisions that repeat are already code, and the two cheap-model pieces in the repo are dormant or dead.

## 1. The idea, for this repo
When an agent workflow makes the same shallow decision many times (label a failure, pick tests, route a PR), a cheap model or a script should make it, not the frontier model. That only pays when the volume is real.

## 2. What already exists (file:line)
- `.github/workflows/ai-code-review.yml:4-5,31-33`: Gemini Flash reviews each PR through a third-party action that has `pull-requests: write` (`:9`). The workflow passes no prompt and no instructions file (`:25-33`).
- `test/laser_show/ui_test/llm_agent.clj:157-167`: sends a screenshot to Gemini Flash-Lite or a local llava model (`:48-49`, `.env.example`) and gets back pass or fail. Its only caller, `ui_test/cases/example_test.clj:9-103`, is one `(comment …)` block, so nothing runs. CI has no `.env`.
- Fan-out: `next-plan` gives each plan folder to a "quick" `explore` subagent (`.agents/skills/next-plan/SKILL.md:18`). `/review-plan` starts six `general` subagents (`.opencode/commands/review-plan.md:17`). The repo pins no model for either.
- Decisions CI already makes in code: skip docs-only pushes (`build-and-test.yml:8-17`), shards (`:88-90`), skip by tag per OS (`:97,103,109`). Agents pick tests by part of the name (`.agents/skills/targeted-ui-testing/SKILL.md:20-26`).

## 3. Evidence of need
Checked by running git, grep and find. The rest comes from reading.
- **No PRs to review.** None of master's 109 merges says "Merge pull request". All are local merges, and all 1,068 commits are the owner's. Nothing shows the reviewer has run since February (`ff11f8a2` changed its trigger). Reviews happen inside agent sessions instead ("by a second agent", `761b0e14`).
- **Few flaky tests, each needing deep analysis.** Five tests carry flaky tags (`projector_drivers_test.clj:538`, `streaming_status_test.clj:218`, `perform_test.clj:177,370`, `dialogs_test.clj:310`). Each note traces a root cause through engine code. A classifier could only say "macOS timing", which the failing matrix row already says.
- **Picking tests is one decision per change, made by the agent that wrote the diff.** A diff-to-test script would do badly, since 45 of 46 UI test files mount the whole app (`fixtures/with-app`).
- **The fan-out is small.** There are 11 plan folders, and planning rule 11 keeps the number low (`.agents/rules/planning-guide.md:30`). `/review-plan` asks for judgement, which is the frontier model's job.

694 commits in November does not mean 694 model decisions.

## 4. Cost and risks here
- A vision model gives fuzzy verdicts ("140 or close to 140", `example_test.clj:85`). This suite already struggles with a macOS runner about 5× slower than Linux (`build-and-test.yml:71-76`). TestFX asserts exact scene-graph state.
- The idle reviewer still hands a third-party action a write token and a Google key, for nothing.
- A subagent's model is a harness setting. The owner uses several harnesses, so pinning one in a repo file wouldn't carry over.

## 5. Recommendation
DROP. When a decision repeats, write code for it, as the repo already does. Two optional clean-ups:
1. Delete the LLM vision harness: `llm_agent.clj`, `cases/example_test.clj`, `driver.clj`, `runner.clj`, the `data.json` dependency (`deps.edn:214`) and `.env.example`. All are untouched since `380ab3d5` (2026-10-07). The 2026-11-07 review proposed this (`06-testing-build-tooling.md` F8, M3 step 3), but its `00-overview.md` doesn't track it.
2. Delete `ai-code-review.yml`, or keep it knowing it only runs when someone opens a PR.

What would change my mind:
- Outside contributors opening PRs regularly (say 10 a week). Then a cheap first pass that checks each PR against `.github/copilot-instructions.md` pays for itself.
- More CI failures than one person can read. First write a script that matches failures to tags and known failures, and use a cheap model only for what is left.
- A feature that has to guess at runtime. None does today. There is no fixture library, and MIDI learn takes whichever control moves past a fixed distance (`src/laser_show/input/learn.clj:29-32`). The co-pilot design is a rule table (`plans/2026-11-21-live-performance-ux/designs/D-co-pilot.md:66-70`), and its one guess is a heuristic that is never applied by itself (`:38`). Laser output should stay deterministic.

## 6. Overlaps
- Dead code and test hygiene: the harness deletion.
- Subagents and parallel fan-out: `next-plan` and `/review-plan`.
- CI security: the third-party action's write token.
