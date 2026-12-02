# Lane B as built: planning guide, plan tools, docs test

**Lane:** B   **Branch:** `practices/b-planning`, from `practices/integration` at `17e72eab`
**Implements:** 05 §5; 13 §5 (agent runs); 15 §5; 18 §5 (work items); 17 §5 steps 3, 4 and 6; 19 §5.2's skill text; 14 §5's template section; 06 §5.3–5.4's skill text; 03 §5.2

## What was done

| File | Change |
|---|---|
| `.agents/rules/planning-guide.md` | 54 → 86 lines (35 in, 3 out). **How much plan**: tiers 0–2 chosen by path, the tier-2 question, the three-part frozen contract. **Rule 11**: pin links with `plan_links.clj` before deleting a plan, or move the cited section into `docs/`; how to read a deleted or pinned plan. **Rule 12**: replace or refactor (15 §5's text). **Working through a plan**: the four resume habits. **Template**: one status word, `Depends on`, `Supersedes`, a `Start here` section, the §9 line, an optional §10 Lanes and merge order, and three notes under it |
| `.agents/skills/next-plan/plans_check.clj` | NEW. The header check (18 §5.3). Warns only, exits 0 |
| `.agents/skills/next-plan/plan_links.clj` | NEW. Pins `plans/` links in `src/`, `test/` and `dev/` as `<path>@<sha>` (17 §5.4) |
| `.agents/skills/next-plan/SKILL.md` | Step 1 runs `plans_check.clj` first. Line 35: design-only work needs a plan first only at tier 2. `Proposed` maps to Ready, Soft-blocked or Blocked. Untracked plan files: read the branch's copy, and report the ones on master. Two examples that cited a deleted plan now cite a live one |
| `.agents/skills/targeted-ui-testing/SKILL.md` | Step 6, the selection bullet and Completion evidence: focused tests locally, the full matrix on CI before the merge, a red run gets looked at and isn't re-run, and the integrator runs the full suites once on the merged tree. New **Frames** section: `cue-sheet!` before (on master) and after, and the `LASER_SHOW_VISUAL=1` tour. Wording matches lane A's `AGENTS.md`, at lane A's request |
| `.opencode/commands/review-plan.md` | Line 31 now reads AGENTS.md first (lane A's wording). The scope table drops `legacy/` (gone) and adds `timeline/`, `output/`, `vibes/`, `djlink/` and `rekordbox/`, which no row covered |
| `.opencode/commands/doc-audit.md` | NEW (17 §5.6). Runs the docs test and plans_check, then checks the directory table, contradictions and status headers. It reports and changes nothing unless asked |
| `test/laser_show/docs_test.clj` | NEW, `laser-show.docs-test`, 5 tests (below) |

Tier-2 surfaces from `41a7a5ec`:
- **Added:**
  - the rekordbox import's keys on a saved show (`:show/track`, `:show/anchor-ms`, `timeline/model.clj:472-479`);
  - Pro DJ Link, where the app joins the DJ's network as a player (`input/djlink.clj`);
  - beat-link;
  - the rekordbox stick and XML, which `rekordbox/` reads and never writes (`onelibrary.clj:16`), pinned by `test-resources/rekordbox/`.
- **Not added:**
  - the djlink connection's start/stop, which drives no light;
  - `[:config :djlink]`, which `persistent-state-mapping` already covers.

## Commits

| Hash | Subject |
|---|---|
| `db8b67d7` | chore(agents): plan_links.clj pins code's links to plans/ as <path>@<sha> (agent practices 17 §5.4) |
| `f6e933dc` | chore(agents): plans_check.clj checks each plan header against git (agent practices 18 §5.3, 13 §5) |
| `56db6b1a` | test(docs): laser-show.docs-test fails on dead paths, unknown aliases, dead names and unpinned plan links (agent practices 17 §5.3) |
| `bfd64d7d` | docs(agents): planning guide: how much plan, replace or refactor, resume habits, status words and Depends on (agent practices 05, 13, 15, 18 §5) |
| `fd359627` | docs(agents): next-plan reads plans_check first; design-only work needs a plan only at tier 2 (agent practices 18 §5.3, 05 §5, 13 §5) |
| `bfb42b3e` | docs(agents): targeted-ui-testing: the full suites run on CI before the merge; contact sheets for frames (agent practices 19 §5.2, 14 §5.3, 06 §5.3-5.4) |
| `68b17fd8` | docs(agents): review-plan reads AGENTS.md and covers today's folders; a doc-audit command (agent practices 17 §5.1, §5.6) |
| `f2c36c14` | test(docs): backticked laser-show.x/name in prose must resolve; short paths resolve under src/laser_show/ (agent practices 17 §5.3) |
| `24702ac5` | docs(agents): targeted-ui-testing and review-plan word their rules as AGENTS.md does (agent practices 19 §5.2, 06 §5.3, 17 §5.1) |

## Tests and runs

All runs were on macOS arm64 with JDK 25.0.5. Write-mode proofs ran in a scratch clone under `/private/var/folders/…/T/opencode/lane-b-scratch`, never in this worktree.

**`laser-show.docs-test`** (`clj -M:mac-arm:test:test-ui-headless -n laser-show.docs-test`, about 10 s alone, mostly loading the namespaces the docs name; in the full suite most of them are already loaded):

| Test | Fails when |
|---|---|
| `instruction-paths-exist` | A backticked or linked repo path in `AGENTS.md`, `.github/copilot-instructions.md`, `.agents/**/*.md`, `.opencode/commands/*.md`, `docs/*.md`, `README.md` or `QUICKSTART.md` is gone. It skips templates (`<x>`, `*`, `OUT/`, `DATE-…`), generated folders and three allowed paths. A short path resolves from the root, from the doc's folder, under `src/laser_show/`, or as the end of any repo path |
| `instruction-aliases-are-in-deps-edn` | A `clj -M:/-T:/-X:` alias isn't in `deps.edn` |
| `doc-code-names-resolve` | An `(alias/fn` in a Clojure block of `AGENTS.md` or `docs/*.md` doesn't resolve, with the alias from the doc's own `require` forms (the latest above the line) |
| `prose-names-resolve` | A backticked `laser-show.x/name` in any instruction file doesn't resolve. A `dev/` namespace is read for a `def` instead, since `dev/` isn't on the test classpath |
| `plan-links-in-code-lead-somewhere` | A `plans/` link in `src/`, `test/` or `dev/` is gone and has no `@<sha>`. A link broken across lines is joined first |

Results:

**Red first, at `56db6b1a`, before this lane's doc fixes:**
- paths: 3 problems: `README.md:50` (lane A's), `next-plan/SKILL.md:82` and `review-plan.md:26`. The last two were fixed in `fd359627` and `68b17fd8`;
- names: 15 (`docs/CSS_COLOR_SYSTEM.md` 13, `docs/PROFILING.md:35-36`);
- plan links: 193;
- aliases: 0.

**Each check seen red on injected cases** (scratch clone): an unknown alias, a missing file and link, a missing var, a missing `dev/` var, a missing `laser-show` namespace, and a pinned and an unpinned broken link.

**Final, this branch alone** (5 tests, 4 failures, all expected):

| Check | Failures | Source |
|---|---|---|
| paths | 5 | `README.md:50`, and `doc-audit.md` ×4 naming `AGENTS.md` (lane A adds it) |
| names | 15 | lane A's docs |
| prose names | 1 | `cue-sheet!` (lane F2) |
| plan links | 193 | the integrator's `plan_links.clj` run |
| aliases | 0 | |

**Trial merge of every lane** (scratch clone, at each branch's head when this was written; F1 conflicted with another lane in `test/laser_show/output/recording_driver.clj`, so only its `output_watch.clj` was copied in): 5 tests, 2 failures. Paths and aliases are clean: lane A's `AGENTS.md` passes, once C's `:reflection` and baseline and D1's `test-resources/idn-reference/` are in. The 2 failures:
- prose names: `cue-sheet!`, which `practices/f2-contact-sheet` at `9446a8d5` doesn't define yet;
- plan links: 194, the 193 plus `test/laser_show/idn/reference_test.clj` → `plans/2026-12-01-agent-practices-review/as-built/d1.md`, which D1's branch doesn't have yet.

**`plan_links.clj --check`** at `24702ac5`:
- 305 links, 0 pinned, 7 broken across lines;
- **189 to pin in 102 files**: vibe-mode 64, cljfx-reactivity 55, timeline-shows 51, timeline-rework 7, show-clock 6, state-integrity 2, modulator-time-base 2, undo-history-boundary 1, probes 1;
- **4 by hand:** `src/laser_show/input/osc.clj:113` names `plans/v3/plan-grid-trigger-v2.md`, which was never in git; 3 broken links point at deleted plans:
  - `src/laser_show/events/handlers/dev.clj:2`;
  - `src/laser_show/subs.clj:3140`;
  - `test/laser_show/ui_test/timeline_visual_test.clj:2`.

In the scratch clone, write mode:
- changed 102 files (+189 −189 lines), and each changed line differs only by its `@<sha>`;
- a second run pins nothing, and every sha resolves with `git show <sha>:<path>`;
- after the 3 broken links were joined by hand, a rerun pinned them, and the link test went green;
- pinning `plans/2026-11-16-output-runtime` at HEAD (3 links), then deleting the folder, kept the link test green.

**`plans_check.clj`** on today's `plans/` (exit 0, about 2.5 s):

63 docs: the ones with a Status line, plus the entry docs.
- **29 start with a status word:** Done 21, In progress 4, Proposed 2, Superseded 1, Future 1.
- **33 start with another word:**
  - Review 22: the 20 practice reports, and the two 2026-11-07 area reviews;
  - Built 3, Open 2, Draft 2;
  - Wanted, Design, API and All, 1 each.
- **1 has no Status line:** `2026-11-07-improvement-review/00-overview.md`.

Other results:
- **6 warnings:**
  - the improvement review's overview has no Status line;
  - output-drivers `00`, `01` and `02` are verified against `0d673ea`, which isn't in master's history (the work landed squashed);
  - keyboard `05`'s Depends on is prose;
  - zones `00` supersedes `zones-ux/00-overview.md`, which still says Draft (17's and 18's finding).
- **Depends on:** rekordbox `00`'s target, `timeline-shows`, is done (deleted in `24542dec`).
- **Unmerged branches:** only `output-drivers` carries a plan's slug. 19 others carry none: `ci-macos-timing`, nine `output-*` leftovers, nine `practices/*`.
- **Untracked plan files:** none in this worktree. The master checkout wasn't checked, since other agents work there.

The script was also checked on fixture plans in the scratch clone:
- present, deleted, missing and unknown-id targets;
- a one-sided and a dangling Supersedes;
- an unknown sha;
- a branch named after its plan;
- an untracked plan on master that a branch has committed.

**kondo**, `--fail-level warning`: `test/laser_show/docs_test.clj` has 0 errors and 0 warnings, and so does each script linted on its own. Linted together, the two scripts share the `user` namespace, so they must be linted one at a time.

## Deviations, and where the brief was silent

- **Template, `Supersedes` only.** The template's `Supersedes / Superseded by` is now `Supersedes` alone: 18 §5.2 stores one direction and has the script derive Superseded by. plans_check still reads the old combined field.
- **Template, `Start here`.** 18 §5.1 moves status prose to Start here, but the template had no such section; it has one now.
- **Branch names.** "One branch per phase" names it `<slug>/<phase>`, so plans_check can match branches to plans; 13 §5 names no branches.
- **plans_check:**
  - a `Depends on` whose target was deleted counts as done (rule 11), not as a warning;
  - a partial supersession ("the options in X") still warns when X isn't marked Superseded;
  - "Behind" counts against HEAD, and "unmerged" means not merged into master (or HEAD, when there is no master).
- **plan_links:**
  - a broken link is listed only if it would need a pin: when, joined, it points at a deleted plan or into an argument;
  - a bare `plans/` in the middle of a line is ignored;
  - a target HEAD doesn't have is listed ("commit the plan first"), not pinned.
- **docs_test, added scope:**
  - the `prose-names-resolve` test goes beyond 17 §5.3. It's there because the lanes hand each other names in prose, and today every such name resolves except the two that other lanes add;
  - it also checks `-X:` aliases;
  - it joins links broken across lines before checking them, which avoids the false positives 17 §4 warns of.
- **review-plan's scope table** was out of date beyond line 31. I updated it, since the file is mine and the docs test flagged its `legacy/`.
- **Left out:**
  - 05 §5's "triggers to tighten later": migrations by default at the first public release, and a deprecation note with an `api-version` bump at the first outside add-on;
  - 15 §5's "reset the branch after 2–3 failed fix rounds".

  The brief listed what to add, and these weren't on the list. Each is one line if the owner wants it.

## Left for the integrator

1. **After the merges,** run `clj -M .agents/skills/next-plan/plan_links.clj` (189 pins). Then fix 4 links by hand:
   1. In `events/handlers/dev.clj:2-3`, `subs.clj:3140-3141` and `ui_test/timeline_visual_test.clj:2-3` (F2's file; no lane owns the other two), join each link onto one line, then rerun the script.
   2. In `input/osc.clj:113`, reword the citation of `plans/v3/plan-grid-trigger-v2.md`, which was never committed.
2. **Q4:** before deleting the keyboard, output-runtime and zones-ux folders and `zones-needs/07`, run `plan_links.clj` with those four paths: it pins 3 links. Join `ui_test/clipboard_test.clj:5` first.
3. **Then run the docs test.** It should be green once `cue-sheet!` and `as-built/d1.md` exist.
4. **Run `/doc-audit` once on the merged tree.** It wasn't run here, because it needs the merged `AGENTS.md`.

## Requests for other lanes

- **F2:** the skill and `AGENTS.md` both name `laser-show.test-support.contact-sheet/cue-sheet!`. Your branch has `sheet!` only, so far. If the name changes, `.agents/skills/targeted-ui-testing/SKILL.md:73` changes with it.
- **D1:** `test/laser_show/idn/reference_test.clj` cites `plans/2026-12-01-agent-practices-review/as-built/d1.md`. The docs test fails until that file is on the merged tree.

## Questions for the owner

- **Status words for reviews.** 22 review reports start their Status with "Review", which isn't a status word. Should a review use "Design only", or should "Review" join the list?
- **The two left-out lines** above: add them to the guide?
