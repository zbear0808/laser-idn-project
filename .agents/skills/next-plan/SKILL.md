---
name: next-plan
description: Survey every plan in plans/, check each against git and the code, and recommend the next best plan, phase or step to work on, with what it needs first. Use when the user asks "what's next", "what should I work on", "which plan next", or wants the open plans ranked. When nothing is left that needs no hardware, it runs the review-plan skill instead.
---

# Pick the next plan

Read-only (but see "Nothing left" in step 4). Don't edit plans, code or git state. If you find a plan header that is wrong or stale, report it; fix it only if the user asks.

An optional focus from the user (an area, a time budget like "half a day", "no hardware", "UX only") narrows the candidates and shifts the weights below. Say how you applied it.

## 1. Inventory

1. From the repo root, run `clj -M .agents/skills/next-plan/plans_check.clj` and read its output first. It has one row per plan doc: the status word (✗ when the header starts with another word), commits since its Last verified against, each Depends on target with that target's state, and who needs or supersedes the doc. Then per plan: its unmerged branches and its untracked or changed files. Then warnings. Use it to choose which docs to read, and to cut the git checks of step 2 down to the candidates.
2. `ls plans/` and note each folder or top-level file. Dated names (`YYYY-MM-DD-topic`) give age; newer usually supersedes older.
3. For each folder, read its entry doc (`00-overview.md`, `00-plan.md` or `README.md`): the `**Status:**` header, `## Start here`, the phase/doc table (its *Size*, *Needs* and *Depends on* columns) and any "Next is …" sentence. Read phase docs past their header only for candidates that survive step 2.
4. Also mine the latest `*-improvement-review/00-overview.md` ranked-priority table for rows marked **Open** or **Partly**, and its "Next" or carry-over sections. These are candidates even when no plan folder covers them yet.
   For UI/state work, also check the latest relevant audit in `plans/`. Treat dated findings and probes as leads to verify against the current code, not as an implementation plan or a permanent priority list.
5. With many folders, give each folder to a parallel `explore` subagent ("quick") that returns the per-item fields below, so the main context stays small.

Record one row per **work item** (a phase or step, not a whole folder):

| Field | Where it comes from |
|---|---|
| Plan / item | path and phase id (e.g. `2026-11-19-output-drivers/02`, D5) |
| State | see step 2 |
| Blocked on | open decision ids (`D4`, `W1–W6`, `Q-Z1`…), another item, real hardware, or nothing |
| ★ defaults? | whether each open decision has a recommended option (★). "Answer only where you disagree" means it's a soft block: one reply from the user unblocks it |
| Size | the plan's own estimate |
| Severity / impact | the plan's own H/M/L, finding ids, or "data loss" / "safety" wording |
| Unblocks | items whose *Needs* or *Depends on* name this one (plans_check's "needed by") |
| Last verified against | the commit in the header |

## 2. Classify, and check against reality

Classify each item: **Done**, **In progress**, **Ready**, **Soft-blocked** (open questions, all with ★), **Blocked** (questions with no default, or an unfinished dependency), **Hardware-only** (needs a real DAC, projector, CDJ, rekordbox stick or a real display, e.g. "still owed: the check on a real projector", a windowed-only UI test), **Design only** (research or options, no plan yet; before work it needs a plan only if it's tier 2 in the planning guide's "How much plan", while tier 0 and 1 work starts from a test or a brief), **Future / not scheduled**, **Superseded**, **Review** (a read-only review's report: mine its open findings as in step 1.4; the report itself isn't a work item). A header's **Proposed** becomes Ready, Soft-blocked or Blocked here, by its open questions. Drop Done, Superseded, Future and Review unless the user asks about them.

Don't trust headers alone. `plans_check.clj` has already counted the commits since each Last verified against, found the unmerged branches named after each plan, and resolved each Depends on. For the candidates, check cheaply:

- **Done claims:** `git log --oneline -1 <sha>` for the cited commits. An item "done on branch X" isn't done on `master`.
- **Open claims:** grep `git log --oneline` and the other plans for the item's id or topic. Plans cross-reference each other (e.g. a step in one folder is done by another), and the newer header wins.
- **Drift:** `git diff --stat <last-verified>..HEAD -- <files the item cites>`. Heavy churn in cited files means a re-check is owed before starting; add that to the item's cost.
- **Conflicts:** unmerged branches or uncommitted changes (`git status --short`) touching the same files.
- **Untracked plan files** (plans_check lists them, with any branch that has the file committed): the live copy is on that branch, so read it there (`git show <branch>:<path>`), not the stale one in this checkout. On `master`, report them under Plan hygiene.

For cljfx candidates, trace one actual interaction against [Reactive state in this app](../../../docs/CLJFX_STATE_MANAGEMENT.md#reactive-state-in-this-app): what the view subscribes to through its supplied `:fx/context`, which ID and value the event carries, and what the handler reads from its current `:state`. For delayed results, identify which request/document still owns them. Distinguish a legitimate frame or gesture store from a second writer of the app database. Give a reproduced wrong-target edit or persistence failure more weight than a proposed cache increase; a cache-size recommendation needs measurements on a representative tab or editor.

## 3. Rank

Rank Ready and Soft-blocked items first; mention Blocked ones only for what would unblock them. Weigh, in roughly this order:

1. **Safety and data loss.** This app drives lasers: anything about unsafe output, safety zones failing open, or losing the user's work comes first. Then correctness bugs with evidence (probes, High findings), then UX, then performance claims with evidence, then polish.
2. **The plan's own pointer.** A "Next is …" in a current `Start here` is a strong signal, provided step 2 confirmed it's still true.
3. **Readiness.** Ready beats soft-blocked beats blocked. A soft block costs one message to the user, so a high-impact soft-blocked item can still win.
4. **Unblocks.** Items that other phases depend on rank up.
5. **Size and freshness.** Prefer the smaller item, and one whose citations are still current, when the above are close. Respect the user's time budget.
6. **No collisions.** Rank down items that overlap in-flight branches or uncommitted work.

Hardware-only items never win unless the user says hardware is available; list them in one line. Without a focus, the default focus is "no hardware" (AGENTS.md, No hardware here).

## 4. Report

**Nothing left.** If no Ready or Soft-blocked item survives the focus, say so in one line and, without asking, run the `review-plan` skill with the focus as its lens (the one exception to Read-only: it writes only its own review folder, on its own branch). Report its overview instead of an empty ranking.

Otherwise keep it short. Use this shape:

```markdown
## Next: <plan path> — <item> (<size>)
Why: 2–4 bullets, each tied to evidence (severity, "Next is" pointer, what it unblocks, probe ids).
Before starting: the decisions to answer (ids and the ★ option, so the user can reply "all ★"), any re-check owed (commits behind, files changed), the branch to start from.
First step: the first commit or test the plan names.

## Runners-up
| # | Item | Size | State | Why not first |

## Blocked
| Item | Waiting on | Unblocked by |

## Parked
One line each: hardware-only items, design-only folders, future work.

## Plan hygiene (only if found)
Headers that disagree with git or with each other, stale "Next is" pointers, done plans that rule 11 of `.agents/rules/planning-guide.md` says to delete, and the warnings plans_check printed (a Status that doesn't start with a status word, a missing Depends on target, a one-sided Supersedes, untracked plan files on master).
```

Cite every claim with a plan path and section (`plans/<folder>/00-plan.md` § 4) or a commit. End by asking whether to start the top pick, answer its open questions, or pick another.
