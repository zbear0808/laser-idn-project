# Brief: building the BEYOND-gap plans (shared context for the lanes)

Five lanes each build one plan from [00-overview.md](00-overview.md). The owner said go on 2026-12-15 ("let's implement each of these in their own parallel worktrees"), so every ★ in each plan is the answer. The two exceptions are safety-stage questions, listed below. Each lane's own brief names its plan, phases, branch and worktree.

## Where

- Every lane branch starts from `beyond-gaps/plans` at the commit that adds this file. That is origin/master `dce04a40` (E-STOP landed) plus the plans.
- Your worktree is `../laser-idn-worktrees/<slug>-<phases>`, on the branch your brief names. Your first shell call runs `git rev-parse --show-toplevel` and `git branch --show-current`. If either differs from your brief, stop and report.
- The integrator, the session that started you, merges the lanes into `beyond-gaps/integration`, runs the gate once and lands on master. You never push, merge into master, rebase, or touch another checkout. Leave the main checkout alone: it belongs to the owner.

## Your role (the lane agent's rules, `.opencode/agent/lane.md`)

- Work and commit only in your worktree, on your branch.
- Read the plan sections you build and re-check their citations at HEAD before you edit. The plans were verified at `113fbdec`, and master has moved since (E-STOP touched `backend/multi_engine.clj`, `views/toolbar.clj` and `views/tabs/projectors.clj`).
- Edit only the files your plan's lane table says you own, plus your plan folder. A change you need in a file another lane owns goes in your reply under "Requests for other lanes", with the exact text.
- For each behaviour change: write the failing test first and run it red, then the fix, run green. Record the red run in the commit body or the as-built note.
- Run focused namespaces only. Never the full unit or UI suite, a 200-seed sweep, `^:timing` tests or a benchmark, even if your plan says so: the integrator runs them once on the merged tree. Load the `targeted-ui-testing` skill before UI work.
- No new dependencies.
- Before you reply:
  - kondo at `--fail-level warning` on `src test`;
  - the reflection check if you touched a type-hinted directory;
  - the `deslop` skill on your branch's diff;
  - `git status` clean.
- Commit as you go: small, one topic each, in the repo's style (`feat(effects): …`, `test(…): …`, `plan(<slug>): …`). After each step, put the commit hash in your plan's Status or Start here (planning guide, "Working through a plan").
- **As built:** write `plans/2026-12-15-<slug>/as-built-<phases>.md`. It gives the commits, the tests run with their results, any deviations and why, the contact sheets (paths, before and after) for any change to frames, and what's left.
- Reply in under 3,500 characters:
  - commits (hash and subject);
  - tests and results;
  - deviations;
  - requests for other lanes;
  - questions for the owner.

## Shared rules for these five lanes

- **AGENTS.md binds you,** read in full: no comments, docstrings on public vars only, no `or` defaults, type hints in the hinted dirs, stale-closure rules, colours through the CSS accessors, stable `:id`s on new controls, `ui/wait-for!` after an interaction.
- **Safety stage, ask first** (AGENTS.md § Safety Stage): don't edit `animation/safety.clj`, `idn/frame_rules.clj`, `events/safety_guard.clj`, `guard-safety`, `projector-frame` or `engine-inputs` in `backend/multi_engine.clj`, `animation/test_pattern.clj`'s brightness clamp, or their tests, unless your brief says the owner said yes. If a safety test fails, stop and report.
- **Two owner yeses are still owed,** and the lanes they affect stop before them:
  - scanner-tuning ST-1: the stage before `guard-safety`, which is P2;
  - projection-geometry Q6 and Q7: audience and the test pattern, which are P5–P6.
- **Files more than one lane touches.** Keep your change to your own lines; the integrator resolves the rest:
  - `test/laser_show/animation/effects_pin.edn` (the effects golden): re-record only your own groups, never the whole file;
  - `test/laser_show/animation/effects_coverage_test.clj` and `registry_property_test.clj`'s id lists;
  - `animation/effects/shape.clj`: Reveal (space-time-modulation) and Corner Pin (projection-geometry);
  - `views/components/preset_bank.clj`: the Abstract tab (abstract-preset) and the import button (own-content);
  - `README.md`'s preset and effect lists;
  - `test/laser_show/perf/scorecard_test.clj` metrics.
- **Unique names for test helpers.** Prefix a new private helper in a shared test namespace with your slug. Two lanes' same-named helpers merge cleanly, and one silently replaces the other.
- **Frames:** a change to `animation/`, `routing/` or an effect gets a contact sheet before and after (`laser-show.test-support.contact-sheet`). The as-built note names both.
- **No hardware here:** add anything that needs a real laser to `plans/2026-11-25-manual-checks.md`. Only scanner-tuning owns that file; anyone else asks it through "Requests for other lanes".
- **Stopping early:** if you stop mid-step, commit on your branch and write "Next is …" in your plan's Start here. If fresh code still fails its named tests after 2–3 fix rounds, stop and report rather than loosen a test.
