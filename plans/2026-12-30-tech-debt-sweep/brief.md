# Tech debt sweep: shared brief

The owner's words: "do a tech debt analysis of each part of this codebase. try and find any jank. any workarounds. or any inefficient architecture, or code that should be reused. or concepts that are mostly reimplemented and share similarities even if exact code isn't reused."

Your message names your area or perspective, its scope and your report file. Everything else is here.

**Where:** worktree `/Users/zubair/Documents/github/laser-idn-worktrees/tech-debt-sweep`, branch `tech-debt-sweep/review`, read at `120e3daba`. Check `git rev-parse --show-toplevel` and `git branch --show-current` in your first shell call. Read `.opencode/agent/reviewer.md` first and follow it: you are read-only and write only your report file (don't commit it; the integrator does). Don't start subagents.

## What to look for, in this order

1. **Parallel concepts.** Two or more things that do the same job in a different shape: state machines, registries, caches, lifecycles, selection, drag, list or row editors, bindings, resolution chains, readers. For each, list every implementation with `file:line`, what is common, what really differs, and whether one abstraction would be deeper or only add indirection. Say "leave apart" when that is the answer. Behaviour where the copies disagree is the best find: say which one is wrong.
2. **Jank and workarounds.** Code that works around another part of the app, a library or an ordering problem: retries, delays, re-dispatches, flags that suppress an event, double writes, sentinels, special cases by id or type in general code, `try` that hides a cause, state kept in two places and synced, forced re-renders, node lookups. Comments are banned here, so nothing is labelled: look at the shape, and use `git log -S` or `git blame` to learn why it exists. Name the root cause and the fix there. If it is needed (a real library or OS bug), say so and drop it.
3. **Inefficient architecture.** Work done at the wrong layer or repeated, data converted back and forth, one change that needs edits in many files (show it with `git log`), wide interfaces, pass-throughs, namespaces with several jobs, dependencies that point the wrong way. Claims about speed are *unverified* unless evidence exists already; don't benchmark.
4. **Code that should be reused.** A helper that exists and isn't used, or logic that belongs in one place.

## What to skip

- `or`/`:or` defaults, public fns that could be private, dead vars and hand-made finite checks: `deslop-repo/*` is fixing these now.
- Style, naming, docstrings, missing tests as such, and features.
- Anything the owner has decided (AGENTS.md, plan decisions). Safety stage: report, and mark "needs the owner's yes"; never propose moving a stage.
- Findings already in earlier reviews: `plans/2026-12-22-improvement-review/00-overview.md`, `plans/2026-12-13-tech-debt-review/00-overview.md`, `plans/2026-12-04-tech-debt/00-overview.md`, `plans/2026-12-14-cljfx-review/`, and their area files. Read the ones for your area. If an old finding is still open and matters, give it one line: its id, and "still open" with today's `file:line`.

## The bar

Report what you would argue for in front of a sceptical maintainer: at most 12 findings, fewer is fine. This code has been reviewed several times, so "this part is sound" is a useful result. Before you write a finding, look for the reason the code is as it is (docs/, callers, git history), and try to refute it. Count lines and call sites by running a command, not by eye.

## Report

Markdown, written early and added to as you go:

1. **Summary**: 3 to 5 sentences, with a plain verdict on the area's health.
2. **Findings**, most valuable first. Each has: a title; kind (parallel concept / jank / architecture / reuse); severity (High: causes bugs or slows most changes here; Med: real cost; Low); `file:line` for every site; what is there and why it costs something, with a concrete example (a bug, a disagreement, a change that had to touch N files); the root cause; the fix, with where the code would live; files touched, size (S/M/L), risk, and the tests that hold it; *Read* or *Ran*; what you did to refute it.
3. **Looked at and left alone**: things that look like debt and aren't, one line each with the reason.
4. **For other areas**: similarities you saw that cross your scope, with `file:line`.
5. **Not read**: what in your scope you didn't read.

Reply with your top 5, one or two sentences each, then the report path.
