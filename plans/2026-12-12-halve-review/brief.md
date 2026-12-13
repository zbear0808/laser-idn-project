# Halve review: shared brief

**Status:** Review (2026-12-12)   **Last verified against:** 5ef3d8be

The owner asked for plans to cut the code size of this repo in half. You are one of eight read-only `reviewer` agents, each with one slice. Your plan file is your report.

## The target and the measure

- **Measure:** `bash scripts/count-loc.sh`, the `Clojure` row's `Code` column (non-blank, non-comment lines of tracked `.clj/.cljc/.edn`). At `5ef3d8be` it is **184,425**; the target is **≤ 92,000**. Count per slice with `git ls-files <paths> | xargs cat | grep -cv '^\s*$'` (close enough).
- **Rough split today (total lines):** `src/` 79,100 (views 25,156, events 11,316, animation 8,562, timeline 6,521, state 3,657, input 3,481, css 3,381, routing 2,948, subs.clj 2,522, vibes 2,125, output 1,652, backend 1,464, rekordbox 1,442, services 1,329, idn 1,123, dmx 705, rest ~2,000); `test/` 108,795 (events 22,869, ui_test 20,228, animation 9,761, timeline 8,328, routing 6,566, views 6,226, backend 5,214, state 4,183, services 3,996, vibes 3,621, input 3,486, subs_test 2,848, test_support 2,628, output 2,016, rest ~7,000); `test-resources/` (ILDA files are data, count only `.edn`), `dev/` 1,275, `scripts/` 2,223. Markdown (`plans/`, `docs/`) is a separate row and not the target; slice 08 covers it anyway.
- Tests are bigger than the code they test (1.4×). Halving is not reachable by tidying: the 2026-12-09 shrink review found ~1.3 % of src (read it with `git show cd9ee11f:plans/2026-12-09-shrink-review/00-overview.md`), and `plans/2026-12-07-consolidation-review/00-overview.md` and `plans/2026-12-11-shrink-followups.md` list what's still open. Don't re-find their items: cite them, and say whether each is still open at HEAD.

## What to produce

For your slice, a plan that reaches **at least half of your slice's lines**, or says honestly how close it gets and what the rest would cost. Sort every proposal into one of four kinds and give each a line estimate (src and test separately) with the evidence behind it (what you counted, grepped or ran):

- **K1 Delete what nothing needs:** dead vars (`clj -M:callgraph dead`, `callers`, `ns-single`), unreachable branches, features with no UI path, tests of deleted or test-only code.
- **K2 Same behaviour, less code:** copies merged into one fn or one table, hand-written views/handlers/subs replaced by data (a spec table driving forms, CRUD handlers, subs), macros where a pattern repeats 10+ times, a library replacing hand-written code (name it, and check `deps.edn` for what's already there), formats made simpler now that nothing old must load (AGENTS.md § No Users Yet: no migrations or shims, so a saved-file reader or writer can be replaced by a generic one).
- **K3 Fewer tests, same guarantees:** example tests a property or a table covers, tests that check a pure fn through TestFX or the pipeline (`clj -M:test-pyramid tests|leads`), copied fixtures and helpers, near-duplicate cases. Name the guarantee each kept test pins.
- **K4 Feature cuts (owner decides):** a subsystem, protocol, dialog or mode whose removal saves a lot. Give src + test + docs lines it takes with it, what a user loses on stage, and what depends on it. Write each as a planning-guide rule-13 question (id `Q<slice>-<n>`, options, ★ with why). Don't decide them; be bold in listing them, because they are where most of the half is.

## Rules that still bind

- Follow `.agents/rules/planning-guide.md` (cite `file:line` for everything that exists, mark NEW, data examples). Use its template loosely: sections 1–4 of review-plan's shape are enough (Summary; Findings with file:line, problem, saving, severity High/Med/Low; Proposed work as Quick wins / Medium / Larger with effort and risk; Order and dependencies on other slices).
- **Safety stage** (AGENTS.md § Safety Stage): list a saving there only as an owner question; never propose loosening a limit or deleting a safety test outright.
- **Outside oracles** (`test-resources/idn-reference/`, `laser-show.idn.reference-test`, idn-mock-receiver): not cuttable.
- **60 Hz path** (`services/`, `backend/`, `idn/`, render fns in `animation/`, `routing/`): a change of shape needs scorecard/contact-sheet evidence later; mark such items *needs evidence*.
- cljfx subs stay fine-grained (architecture-review § Limits): shrink them by tables or generation, never by coarsening.
- The no-comments rule, kondo bans and dependency direction stay. A K2 that adds a macro must say how kondo will lint it (`.clj-kondo/hooks/` or `:lint-as`).
- Read-only: write only your own file. Run at most `clj -M:callgraph …`, `clj -M:test-pyramid …`, kondo on your paths, or one focused test namespace. No full suites, UI suites, sweeps, benchmarks or the app.

## Slices

| # | Slice | File | Scope |
|---|---|---|---|
| 01 | Feature inventory | `01-features.md` | All of `src/`: every user-facing subsystem with its src/test/docs lines, its UI entry points, what depends on it; the K4 list. Others only cite it. |
| 02 | Views and CSS | `02-views-css.md` | `src/laser_show/views/**`, `src/laser_show/css/**`, `test/laser_show/views/**`, `test/laser_show/css/**` |
| 03 | Events, state, subs | `03-events-state-subs.md` | `src/laser_show/{events,state,common}/**`, `subs.clj`, `app.clj`, `dev_config.clj` (src side; tests only where they force src shape) |
| 04 | Pure domain | `04-pure-domain.md` | `src/laser_show/{animation,routing,timeline,vibes,triggers,djlink}/**`, `resources/` presets (src side) |
| 05 | Devices and output | `05-devices-output.md` | `src/laser_show/{idn,output,backend,services,input,dmx,rekordbox,profiling}/**`, `java/` (src side) |
| 06 | Tests: events, subs, state, UI | `06-tests-app.md` | `test/laser_show/{events,state,ui_test,test_support}/**`, `subs_test.clj`, `rekordbox_import_subs_test.clj`, top-level `test/laser_show/*.clj` |
| 07 | Tests: domain and devices | `07-tests-domain.md` | `test/laser_show/{animation,routing,timeline,vibes,triggers,djlink,backend,services,input,output,idn,dmx,rekordbox,perf,common,profiling}/**`, `test-resources/**/*.edn` |
| 08 | Tooling, dev, docs, plans | `08-tooling-docs.md` | `scripts/`, `dev/`, `build.clj`, `.clj-kondo/` (hooks), `.agents/`, `.github/`, `docs/`, `plans/` (done plans, as-built notes, review folders that rule 11 says to delete) |

Everything is under `plans/2026-12-12-halve-review/` in the worktree `../laser-idn-worktrees/halve-review` (branch `halve-review/review`, from `origin/master` at `5ef3d8be`). Read the code there.

Finish your reply with: your slice's lines today, the total saving by kind (K1–K4, src/test), your top 5 items, and the plan path.
