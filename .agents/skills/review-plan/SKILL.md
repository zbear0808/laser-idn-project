---
name: review-plan
description: Run a parallel, read-only review or audit of the codebase (by area, or through a lens the user names such as tech debt, UX perspectives, redundant tests, a library's patterns, or a performance concern), check its High findings, and merge the reports into one improvement plan. Use when the user asks to audit, review or analyse the code with subagents, or next-plan finds nothing left to do.
---

# Review the codebase in parallel

Run a parallel, read-only improvement review of this codebase (Clojure + cljfx/JavaFX laser show app that outputs over ILDA IDN).

Optional focus from the user (or from next-plan): areas, an extra focus, or a lens.
- Empty: review all six areas below.
- Areas named: run only those. Any other text is an extra focus that every agent weighs.
- **A lens** (tech debt, architecture (the `architecture-review` skill sets its agents and rules), UX from different users' views, redundant tests, a library's patterns, a speed concern): split the agents by the lens's perspectives instead of the areas, keep the shared instructions, and name the files `01-<perspective>.md`…. For a UX or design lens, take the UI gallery first (the app-repl skill) and give each agent the folder: its index.md says what each screenshot shows.

## Setup

1. Let `DATE` be today's date (YYYY-MM-DD), `SLUG` be `improvement-review` (`<lens>-review` for a lens), and `OUT` be `plans/DATE-SLUG/`.
2. A review's files live on a branch, never untracked on master (AGENTS.md). Make its worktree from `origin/master`: `git worktree add -b SLUG/review ../laser-idn-worktrees/SLUG origin/master`. The branch is named as the planning guide names phase branches, so `scripts/lanes` finds the plan from it. `OUT` is in that worktree, and every agent below reads the code there.
3. Skim `plans/` for earlier `*-improvement-review/00-overview.md` files. If one exists, tell each agent its path so it can mark earlier findings as fixed, still open, or regressed, instead of rediscovering them.

## Launch agents

Launch one `reviewer` agent (`.opencode/agent/reviewer.md`) per area **in a single message, in the background**, so they all run in parallel. Do not do their work yourself while they run.

| # | Area | File | Scope |
|---|------|------|-------|
| 01 | Views / UI / CSS | `01-views-ui.md` | `src/laser_show/views/**`, `src/laser_show/css/**`, how views consume subs. Component structure, reuse, render performance, stale closures, CSS consistency. |
| 02 | Events / state | `02-events-state.md` | `src/laser_show/events/**`, `src/laser_show/state/**`, `src/laser_show/subs.clj`, `src/laser_show/subs/**`, `src/laser_show/app.clj`, `src/laser_show/common/**`. Handler design, state shape, subscriptions, side-effect isolation, undo/persistence. |
| 03 | Animation / effects | `03-animation-effects.md` | `src/laser_show/animation/**`, `src/laser_show/timeline/**`. Effect/modulation pipeline, timeline playback, per-frame performance, composability, preset format. |
| 04 | Output pipeline | `04-output-pipeline.md` | `src/laser_show/idn/**`, `output/**`, `backend/**`, `routing/**`, `services/**`, `profiling/**`, `java/**`, IDN spec PDFs in `docs/`. Protocol correctness, output drivers and add-ons, timing/threading, network errors, zone routing, hot-path performance. |
| 05 | Input / triggers | `05-input-triggers.md` | `src/laser_show/input/**`, `src/laser_show/triggers/**`, `src/laser_show/vibes/**`, `src/laser_show/djlink/**`, `src/laser_show/rekordbox/**` and their tests. MIDI/OSC/keyboard/gamepad handling, CDJ sync and the rekordbox import, trigger and vibe semantics, threading, latency, integration with events/state. |
| 06 | Testing / build / tooling | `06-testing-build-tooling.md` | `test/**`, `deps.edn`, `build.clj`, `.github/**`, `dev/**`, `src/laser_show/dev/**`, `dev_config.clj`, `.clj-kondo`, install scripts, docs for running things. Coverage gaps, test quality, CI, packaging, lint, dead code, DX. |

The reviewer agent already carries the read-only rules and the report shape: it writes only its own file in `OUT` and never commits. Each brief holds its area (or perspective), its scope, its output path (`OUT/<file>`), any prior overview path, any extra focus from the user, and these shared instructions:

> Produce an IMPROVEMENT PLAN for your assigned area only; your plan file is your report. Read docs/ for your area. For cljfx, use [Reactive state in this app](../../../docs/CLJFX_STATE_MANAGEMENT.md#reactive-state-in-this-app): trace the view's subscription, the intent it sends, and the state or runtime resource that owns the result. Check plans/ for existing plans and audits in your area; reference them rather than duplicating them, and flag stale ones.
> Read the code in your area thoroughly. Look for bugs and correctness risks, performance issues (real-time output, so watch allocation and latency in hot paths), duplication and missing abstractions, unclear naming and structure, error-handling gaps, behaviour that a plausible change could break with no test going red (name the change), and violations of the project's own conventions.
> Write Markdown with these sections: 1. Summary (3–5 sentences). 2. Findings: a numbered list, each with file:line refs, the problem, why it matters, and a severity (High/Med/Low). 3. Proposed improvements: Quick wins / Medium refactors / Larger efforts, each with concrete steps, files touched, effort (S/M/L) and risk. 4. Suggested order of work and dependencies on the other areas (views/UI, events/state, animation/effects, output pipeline, input/triggers, testing/build/tooling).
> Be specific and evidence-based; no generic advice. Say clearly which findings you verified by running something and which come from reading the code. Finish by replying with your top 5 recommendations and the plan path.

## Check the High findings

When all agents have finished, give the High findings to fresh `reviewer` agents (a few findings each, in parallel), which confirm or refute each one against the code at HEAD and reply with a verdict per finding: confirmed, refuted (and why) or unverified. Plan writers once found 24 overstated findings in one review. Mark each High finding's verdict in its area file and in the overview.

## Overview

Commit the area files as the agents finish. Write `OUT/00-overview.md`. Under its title, put the header `.agents/skills/next-plan/plans_check.clj` reads: `**Status:** Review (DATE)   **Last verified against:** <HEAD's short hash>`. Then:
- A table of area plans with finding counts, and how many High findings were confirmed or refuted.
- **Cross-cutting themes**: issues reported by two or more areas, with one central fix each.
- **Ranked priorities** grouped into phases: Phase 0 safety net (tests/CI), Phase 1 quick correctness wins, Phase 2 structural fixes, Phase 3 performance and polish. Tag each item with the area numbers. Refuted findings don't rank.
- Dependency notes and open decisions for the user, written as the planning guide's rule 13 says.
- If a prior overview existed: a short "Since last review" section (fixed / still open / new).

Commit it on `SLUG/review` and push the branch. Then give the user a concise summary of the top themes and phases, and offer to write one plan per phase or finding cluster with parallel planners on the same branch: `reviewer` agents that each write one plan file, which you commit, or `lane` agents that commit their own. Or offer to start a phase.
