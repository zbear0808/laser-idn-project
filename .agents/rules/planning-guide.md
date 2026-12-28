---
trigger: model_decision
description: Instructions for writing a plan. Assume the user wants these whenever they ask you (or a subagent) to 'plan' a feature, refactor or fix. Subagents writing plans must be told to follow this file.
---

# Planning guide

A plan describes changes to *this* codebase. It must be grounded in the code as it is today.
**Don't write implementation bodies.** Do write data examples: EDN state shapes, event maps, and input → output tables. Those are what catch logic errors.

Before writing, grep `plans/` (especially the latest `*-improvement-review/`) for your area, so you don't duplicate an open item or prescribe a design that is already a finding.

## How much plan

The paths a change touches set the tier, not how small the change feels.

- **Tier 0, no plan:** CSS, labels, layout, session-only UI state, a one-handler bug with a repro. Write the failing test first, except for CSS, a label's words or layout, and give the reason in the commit message.
- **Tier 1, a brief of 40 lines or fewer:** the repro, the files, the rule to keep and the named tests, then "As built".
- **Tier 2, the full template plus a contract,** when the change touches:
  1. saved files: `persistent-state-mapping` (`state/persistent.clj`), `state/rig_file.clj`, `[:config :input :trigger-map]` (its saved actions are `{:type …}` maps, not event keys), and the rekordbox import's keys on a show (`:show/track`, `:show/anchor-ms`; `timeline/model.clj`);
  2. wire formats: IDN (`idn/stream.clj`), LSPS v1 (`docs/OUTPUT_DRIVERS.md` §3), and Pro DJ Link, where the app joins the DJ's network as a player (`input/djlink.clj`);
  3. outside APIs and files: `laser-show.output.api`, the driver map, `laser-show-addon.edn`, the plugin API, beat-link, and the rekordbox stick and XML, which `rekordbox/` reads and never writes (pinned by `test-resources/rekordbox/`);
  4. the driver and engine lifecycle: open, send, close, stop, config resend;
  5. safety: safety zones, BLACKOUT, the show lock, audience gating. Here a mistake harms someone instead of costing rework.

  A tier-2 plan doesn't ask whether files, add-ons or bridges made before the change must still work: the app has no users, so the answer is always no (AGENTS.md § No Users Yet; the owner, 2026-12-09). It needs no migration, legacy fixture or version bump. Its contract has two parts: a contract doc with EDN or byte examples, and a pin committed before the change (a byte test, a golden recorded first, or a round trip) for the behaviour the plan means to keep. The plan names the test or walk that holds that behaviour once the change is done, and deletes the pin in its last phase, after any case only the pin catches has moved there; a safety-stage pin stays. Where the plan means to change the output, it changes the pin in the same commit.

## Rules

1. **Cite everything that exists.** Every existing namespace, function, event key, effect key and state path you mention gets a `file:line`. Anything new is marked **NEW**. If you can't find it, don't name it.
2. **Current behaviour first.** Describe what the code does now and the root cause before proposing any target design.
3. **Reuse before you create.** List what already exists that you'll reuse or extend. Justify every NEW namespace or function.
4. **State placement.** For each new or changed key, say:
   - **where it lives:** document (saved + undo), UI state, or a runtime atom (threads, devices, sockets, high-frequency data);
   - **who writes it:** for app state, which handler returns the change to the event pipeline; for a runtime resource, which effect or thread owns it;
   - **whether it enters undo/dirty tracking.**

   Check against [Reactive state in this app](../../docs/CLJFX_STATE_MANAGEMENT.md#reactive-state-in-this-app). For UI state, name the consuming view's subscription. For async writes, identify the completion event and how it recognizes the current request. Never `swap!` app state from outside the event flow.
5. **Handlers are pure; side effects are registered effects.** List each side effect (file I/O, clipboard, dialogs, devices, network) as a named effect key, and say whether it already exists in `events/core.clj`.
6. **Trace the call path.** For every event you change or hook, name its dispatcher (`file:line`).
7. **Algorithms get examples and invariants.** Give 3–5 input → output examples as data, plus the invariants (e.g. "never removes items", "channels are 0-based internally"). These become the tests.
8. **One location per item.** No "A or B". Put alternatives in a separate *Alternatives considered* section.
9. **Performance claims need evidence.** Cite a benchmark or profiler run, or label the claim *unverified*. The output path is real-time, so name the thread and frame rate involved.
10. **Name the acceptance tests.** List them as test vars (`ns/test-name`) with their fixtures and layer, existing vars that get a row first, new ones marked **NEW**, not "verify it works". MIDI/OSC fixtures must match what the libraries actually emit.
11. **One copy, kept current.** No `v2/` or `v3/` copies. Edit in place and keep the status header accurate. When the work is done, mark it done and delete the plan; git history keeps it. `src/` and `test/` never cite a plan or doc (`laser-show.docs-test` fails on one). Before deleting it, pin the other links to it: `clj -M .agents/skills/next-plan/plan_links.clj <folder>` rewrites them in `dev/`, `plans/`, `docs/` and `.github/` as `<path>@<sha>`. To read a deleted plan: `git log --diff-filter=D --format=%h -1 -- <path>`, then `git show <hash>^:<path>`. A pinned link reads with `git show <sha>:<path>`. A probe and what it prints stay out of `plans/` (plans_check warns on any file there that isn't Markdown, a mockup or an image): run it from scratch, put its numbers in the plan, and cite the commit it ran at.
12. **Replace or refactor.** If the abstraction is the problem, say which you'll do and why. Replace (write the new one, delete the old in the same phase) only if: (a) the module has a narrow seam and its callers are listed with `file:line`; (b) named tests, plus golden data for output or saved files, pass on the *old* code first; (c) `persistent_test` and the add-on tests stay green, or the phase changes them on purpose (no migration is needed: AGENTS.md § No Users Yet). Otherwise refactor in place. Registries and view namespaces are refactored, never regenerated.
13. **Questions for the owner.** Give each open decision an id, one sentence of context in the owner's terms (what changes on stage, in the UI or in a saved show; define any word the owner didn't use), 2–4 options with what each costs, a ★ on the one you recommend and why, and what it blocks. End the list with "reply all ★, or name the ids you'd change".

## Working through a plan

- One branch per phase, named `<slug>/<phase>`, where the slug is the plan's folder name without its date.
- After each step, commit and put the hash in the phase's Status.
- Before stopping mid-step, commit on the branch and write "Next is …" in Start here.
- On a phase branch, if fresh agent code still fails its named tests after 2–3 fix rounds, reset the branch and re-run the phase with a tighter contract.
- A plan's live copy lives on its branch, never untracked on master.

## Template

```markdown
# <Title>

**Status:** <one status word> (<commits or a date>)   **Last verified against:** <commit>
**Depends on:** <folder-slug>/<id>, … | none   **Supersedes:** <plans/ paths or none>   **Related findings:** <e.g. 02 #7, 05 F9>

## Start here
What's done, what's next ("Next is …"), what to read first.
## 1. Current behaviour (file:line)
## 2. Root cause
## 3. Reuse / extend
| Existing thing (file:line) | How it's reused |
## 4. Changes per namespace
- `laser-show.x.y` (existing, file:line): what changes
- `laser-show.x.z` (NEW): purpose; fns with their params
## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
## 6. Events and effects
| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
## 7. Data examples and invariants
## 8. Tests (rule 10: existing vars first, then **NEW**; layer, fixtures)
## 9. Out of scope / alternatives considered
Replace or refactor (rule 12): which, and why.
## 10. Lanes and merge order (optional: parallel agents)
| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
```

- **Status** starts with one of next-plan's states: Proposed, Ready, In progress, Blocked, Hardware-only, Done, Superseded, Design only, Future, Review (a read-only review's report). Prose about it goes in Start here.
- **Depends on** names what this plan needs, by folder (with or without its date) and phase or item id. Store that direction only, and don't copy the target's status: `clj -M .agents/skills/next-plan/plans_check.clj` shows each target's state, and the reverse edges. A newer plan names the one it **supersedes**; the older one's Status becomes Superseded.
- **Lanes**, when agents build a plan in parallel: split them by the files and interfaces each owns, once the plan's decisions are answered. One owner merges them and runs the gate once on the merged tree: every suite locally, and CI's Linux and Windows jobs (the `integrate` skill).
