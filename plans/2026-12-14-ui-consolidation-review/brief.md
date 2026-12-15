# UI consolidation review: shared brief

**Status:** Review (2026-12-14)   **Base:** origin/master 4e9fd7bd   **Branch:** ui-consolidation-review/review
**Worktree:** /Users/zubair/Documents/github/laser-idn-worktrees/ui-consolidation-review (read all code here)

## The ask (the owner)
"Figure out how we can consolidate some of our UI code, maybe reuse more components, simplify other UI, get rid of some components."
UI code today: views/ 23.6k lines, css/ 2.8k, subs/ + subs.clj ~2.9k (src/laser_show/). Biggest files: tabs/projectors.clj 718, components/rig_strip 616, list 600, timeline_editor 596, show_table 588, canvas_interaction 574, timeline/header 558, custom_param_renderers 527, subs/vibes 527, parameter_controls 522, modulator_param_control 516.

## Prior work: don't rediscover, mark status
- plans/2026-12-07-consolidation-review/01-views.md and 00-overview.md (views findings F1..F16; the halve review said F10/F11/F13 were still open). An updated status of that review is on branch consolidation-status/review (`git show consolidation-status/review:plans/2026-12-07-consolidation-review/00-overview.md`).
- plans/2026-12-12-halve-review/02-views-css.md and 00-overview.md (left on purpose: "view builder fns (02 item 3)", consolidation F10/F11/F13).
- plans/2026-12-12-simple-ux-review/00-overview.md and plans/2026-12-03-ux-review/ (UX findings; S2 Zone Groups tab overlaps Projectors, etc.).
- For each earlier finding that touches your scope: fixed / still open / regressed, at HEAD.

## What to look for
1. **Reuse**: near-copies of the same widget shape (a labelled slider row, a settings card, a list with select/rename/delete, a bank of pads, a canvas editor's drag loop, a dialog's header/footer, an enable toggle + status dot). Name each copy with file:line, propose the one shared component and its props, and count lines saved (verified by reading both, not estimated from file sizes).
2. **Existing shared components underused**: components in views/components/ (settings_card, commit_field, inline_edit, text, status_dot, tabs, tabbed_bank, list, measured, dialogs/common…) that other sites re-implement by hand.
3. **Simplify**: components with more props/branches/modes than their callers use; wrappers that only pass through (deletion test: if you delete it and inline it, does complexity drop?); deep `:fx/type` nesting that a builder fn would flatten; subs that compute view layout or views that compute domain values.
4. **Remove**: components with one caller that could merge into it, dead props, dead CSS classes, whole components/surfaces that duplicate another (e.g. two places to edit the same thing).
5. **CSS**: duplicated style rules across css/ modules that a shared class would cover.

Keep: AGENTS.md's rules (stale-closure-safe event maps, stable `:id`s TestFX uses, colour accessors, no comments, no `or` defaults). A merge that would break a TestFX test's `:id` counts as a cost; name the test.

## Report shape
Your file only, in plans/2026-12-14-ui-consolidation-review/. Markdown:
1. Summary (3–5 sentences, with your verified total line saving).
2. Findings: numbered `<prefix>-N`, each with file:line refs at 4e9fd7bd, the problem, why it matters, the fix (the shared component and its props, or what to delete), lines saved, risk (which tests/ids), severity High/Med/Low, and *Read* or *Ran*.
3. Proposed work: Quick wins / Medium refactors / Larger efforts with steps, files, effort S/M/L, risk.
4. Order and dependencies on the other perspectives (01 settings & forms, 02 lists/banks/grids, 03 parameter & visual editors, 04 timeline & shows, 05 tabs/dialogs/chrome, 06 CSS & subs, 07 UX: what to remove).
5. Owner questions (only real decisions, e.g. removing a user-visible surface).
Be specific and evidence-based. Finish by replying with your top 5 recommendations and the plan path (under 3,500 characters).

## Reviewer rules (from .opencode/agent/reviewer.md)
- Change no repo file but your report; scratch probes go outside the repo. Git: read-only commands only (no commit, checkout, switch, stash, reset…).
- Read and grep first. Run only what a claim needs: kondo on your paths, `clj -M:callgraph callers|why <var>` for dead-code claims, or one focused test namespace. Never the full suites, the UI suites, ^:timing tests, seed sweeps, the scorecard, a benchmark or the app: other agents share this machine. No REPL.
- Write the report file early and add to it as you go.
