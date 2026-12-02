# 18. Work and dependency graphs

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d (counts taken at `d37a9449`, 4 commits later)
**Verdict:** ADAPT   **Confidence:** Medium   **Effort if done:** S (≤ half a day)
**In one line:** Skip Beads and any code graph. Give each plan a one-word status and a `Depends on` line, and have a script check both against git before `next-plan` reads prose.

## 1. The idea, for this repo

There are two graphs. The first is work items (plans, phases, decisions, hardware checks) with explicit edges, so "what's ready" is a query. The second is code impact: "if I change namespace X, which tests are affected?" In this app the show chain is cue → target → zone map → zone group → projector.

## 2. What already exists (file:line)

- Ids (Z3, O1, S4) and phase tables with *Needs*/*Depends on* columns (`plans/2026-11-19-zones/00-overview.md:124-135`, `plans/2026-11-16-output-runtime/00-overview.md:104-113`), an ASCII graph (`zones/00-overview.md:143-147`) and one `**Depends on:**` header (`plans/2026-11-25-rekordbox-cdj-sync/00-overview.md:5`). All of it is prose. The template has no Depends-on field (`.agents/rules/planning-guide.md:37-38`).
- `next-plan` rebuilds the graph on every run (`.agents/skills/next-plan/SKILL.md:20-31`). It runs git checks (`:37-42`), reports hygiene (`:78-79`) and leaves the pick to the user (`:82`).
- 88 of 701 commit subjects since 2026-11-01 cite items, e.g. "(S4, 07 §4.10-§4.11)". None cites a GitHub issue (5 `#[0-9]` hits: CI run numbers, a colour, "02 #21").
- Code: `src/laser_show/dev/reload.clj:33-53` already builds a tools.namespace graph, and clj-kondo runs in CI (`.github/workflows/build-and-test.yml:63-64`). The runner selects tests by name, `-n` or `--shard`, not by what changed (`test/laser_show/test_runner.clj:7-14`). `targeted-ui-testing` leaves the choice to judgement (`SKILL.md:12`) and requires both full suites (`:34-39`).

## 3. Evidence of need

Beads facts are from its README. The rest I ran: grep, git, and a rough Python parse of the `ns` forms.

- **Reading cost.** `plans/` has 77 docs: 19,910 lines, 2.3 MB. Step 1 of `next-plan` reads 241 KB of entry docs and 43 KB of phase headers. That is about 70k tokens before any git check, hence its subagents (`SKILL.md:18`).
- **Status isn't a field.** 41 docs have a `**Status:**` line. Its first word takes 13 different values; the template allows 3. The median line is 284 characters and the longest 1,896 (`output-runtime/00-overview.md:4`). 21 phase docs say Done but stay because a hardware or manual check is owed, a state only the skill names (`SKILL.md:35`).
- **Headers disagree with git:**
  - rekordbox `00-overview.md:5` depends on `timeline-shows/` "(Proposed)". That plan was finished and deleted today (`24542dec`). The untracked copy here says Proposed (`:3`), the copy on branch `rekordbox-cdj-sync` says In progress, and 8 rekordbox branches are unmerged.
  - `plans/2026-11-18-zones-ux/00-overview.md:4` says "Nothing has been built yet" and has no Superseded-by line. `zones/00-overview.md:4-5` says the work is Built and supersedes it.
  - `plans/2026-11-07-improvement-review/00-overview.md:29`: row 11 says Done, then "Left: the clipboard helper". That file no longer writes state. The table dates from `111f3a0` (`:22`), 565 commits back.
- **Ids are folder-local.** Q1 is "fix tap tempo" in review 01, "fix MIDI decoding" in review 05, and one open question copied into two zones folders (`zones-needs/09-questions.md:130`, `zones/10-questions.md:12`). 19 of 51 cited plan paths point to deleted plans. That means done, but only git can tell it from a typo.
- **Upkeep is real.** 140 of 593 non-merge commits since 2026-11-01 change only `plans/` (e.g. `15616e71`, "bring statuses up to date").

**Code impact.** All 47 UI test namespaces reach the whole app through `test/laser_show/ui_test/fixtures.clj:15`. The median src namespace reaches 110 of 214 test namespaces. Events route by keyword (`src/laser_show/events/handlers.clj:44-64`), so a call graph misses the view → handler edges. Impact-based selection can't shrink the slow suite.

## 4. Cost and risks here

Beads (github.com/gastownhall/beads) is a Go CLI backed by a Dolt database in `.beads/`, synced to `refs/dolt/data`. `bd init` adds AGENTS.md and agent hooks to a repo that runs on `.github/copilot-instructions.md`. Plans carry data examples, ★ decisions and as-built notes, so Beads would hold only the nodes: a second copy to keep in step, against rule 11 (`planning-guide.md:30`). Its own best-practice guide says to plan outside Beads and import. One developer with ten plan folders doesn't need claims or `bd ready`.

A header convention costs little. Like the template, it drifts unless something checks it.

## 5. Recommendation

**Work items: ADAPT.**
1. In the template, start `**Status:**` with one of the skill's states (Proposed, Ready, In progress, Blocked, Hardware-only, Done, Superseded, Design only, Future). Move the prose to Start here.
2. Add `**Depends on:** <folder-slug>/<id>, … | none`, with no copy of the target's status (rekordbox's "(Proposed)" went stale). Store one direction only. The script derives Blocks and Superseded-by, so a link can't be one-sided like the zones-ux one.
3. Add `.agents/skills/next-plan/plans_check.clj`, run with `clj -M` like `app-repl/nrepl_eval.clj`. Per doc it prints the status word, each dependency (present, deleted at <sha>, missing), any dangling Supersedes, commits behind its verified sha, and unmerged branches matching the slug. `next-plan` step 1 reads this table first. It warns; it doesn't fail CI.
4. Fix headers as plans are touched. The user still picks: no claiming, no auto-scheduling.

**Code impact: DROP.** Grep for direct requirers, plus the `x.clj` → `x_test.clj` mirror, is enough, and the full suites run anyway. Revisit this if UI tests stop mounting the whole app, or if the sharded full run gets too slow to run once per phase.

**Product graph: KEEP.** `routing/refs.clj:1-30`, `routing/zone_maps.clj:306` (`usage`: "Used by 3 cues and 1 show", `af47726a`), `routing/targets.clj:40,305` and `routing/rig.clj:501,528` derive the graph from the document on demand, so it can't drift.

## 6. Overlaps
- 10: same call on code: no hand-kept feature map.
- 14: claiming work only matters with many parallel implementers.
- 05: fold these template changes into 05's planning-guide edits.
