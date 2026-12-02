# 17. Context hygiene

**Status:** Review, no decisions yet   **Last verified against:** d37a9449 (master, 4 commits past 0bb4814d; one of them, `24542dec`, deleted a plan and is part of the evidence)
**Verdict:** ADAPT   **Confidence:** High   **Effort if done:** S (≤ half a day); pruning the done plans is extra and is the user's call
**In one line:** Keep deleting finished plans, but add one unit test that fails on dead paths, dead `ns/fn` names and links to deleted plans. Make OpenCode load the main instructions file, and clean up the files nobody has touched since February.

## 1. The idea, for this repo

What goes stale here is 22 instruction files (4,701 lines, 211 KB) and `plans/` (before this review, 147 files: 19,910 lines of Markdown and 2,142 of probes). About 700 commits have landed since 1 November. Stale context takes three forms:

1. guidance that never reaches the agent;
2. guidance that names code that no longer exists;
3. links from code to plans that have been deleted.

The janitor this repo can afford has two parts: a script that checks all three, and pruning by hand when a plan finishes. An agent that crawls the repo all the time doesn't pay off for one developer.

## 2. What already exists (file:line)

- Rule 11 says to delete a plan once it's done (`.agents/rules/planning-guide.md:30`). Rule `:11` says to grep `plans/` before writing a new plan.
- The deleting does happen. Seven commits removed 94 plan files (`5d64e98e` to `24542dec`). The lessons of `plans/2026-11-07-improvement-review/07-old-plans-audit.md` held: there are no `v2/` or `v3/` copies and no plans that name made-up namespaces.
- `next-plan` reports plan hygiene but fixes nothing (`.agents/skills/next-plan/SKILL.md:8`, `:78-79`).
- One manual sweep has been done: `44bf2a43` (2026-11-24) aligned eleven guidance files on one topic, state and reactivity. Every path and name in those files still exists. Their problems are gaps and wrong pointers (table rows 1–3).
- Nothing is automated, and CI skips commits that only change docs (`.github/workflows/build-and-test.yml:8-14`).

## 3. Evidence of need

**What each harness loads.** This comes from the OpenCode, Copilot and Antigravity docs; I checked the files with `ls`.

- **OpenCode** loads `AGENTS.md` (or `CLAUDE.md`) and any `instructions` in `opencode.json`. None of these exists, in the repo or globally, and this session got no project instructions. So OpenCode agents never see the state-write rule or the UI regression requirement unless they open `.github/copilot-instructions.md` themselves. Skills and the command do load.
- **Copilot** reads `.github/copilot-instructions.md`. In VS Code, the CLI and the cloud agent it also reads `AGENTS.md`, and it sends both if both exist.
- **`trigger: model_decision`** is the rule format of Google Antigravity's `.agents/rules/`. Neither OpenCode nor Copilot reads that folder, so the planning guide reaches an agent only when a prompt names it.

**Stale or contradictory guidance.** "Ran" means a script or grep confirmed it; "read" means I found it by reading.

| file:line | says | reality | evidence |
|---|---|---|---|
| `.opencode/commands/review-plan.md:31` | "skim README.md, CONTRIBUTING.md and docs/ for conventions" | The conventions are in `copilot-instructions.md`. `CONTRIBUTING.md` (36 lines, one commit in 2025-12) has none | read |
| `.github/copilot-instructions.md:13-23` | Key Directories table, 8 rows | It leaves out 11 of the 18 directories: `routing/` 3,622 lines, `input/` 2,649, `idn/` 2,284, `timeline/` 1,844, `output/` 1,751, `services/` 994, `profiling/` 915, plus `common/`, `triggers/`, `experiments/` and `dev/`. That is about 20% of `src/` | ran (`ls`, `wc`) |
| `.github/copilot-instructions.md:22` | "`backend/` IDN streaming to laser hardware" | The IDN code moved to `idn/` in `7af183ee`. The backend now streams through output drivers (`backend/streaming_engine.clj:2-3`) | read |
| `README.md:50` | links `src/laser_show/backend/idn_stream.clj` | That file has been gone since `7af183ee` (2025-12-26). The README has had 22 commits since | ran |
| `README.md:163-165` | the UI tests have 8 feature namespaces | There are 46 `*_test.clj` namespaces | ran |
| `docs/CSS_COLOR_SYSTEM.md:148-246` | 15 accessors, e.g. `css/accent-danger`, `css/status-color`, `colors/hover-color` | `7281c3ec` (2026-01-18, "cleanup linting") deleted them. The doc was last edited 5 days before that, and `copilot-instructions.md:142` still links to it. The docstring at `css/core.clj:15` is stale too | ran; `git show 7281c3ec` |
| `docs/PROFILING.md:35-36,58` | `(fp/print-stats)` | No such function. The nearest is `get-recent-stats` (`profiling/frame_profiler.clj:132`) | ran |
| `docs/PROFILING.md:5` | `clj -M:dev` | It has no platform alias, though `targeted-ui-testing/SKILL.md:41` says always add one | read |
| `QUICKSTART.md:72-88` | "Start a REPL": `clj -M:dev:jfr:laser-show:win` | Without `:repl`, `-main` only calls `start!` (`app.clj:440-445`), so there is no nREPL. Calva (`.vscode/settings.json:10`) and `app-repl/SKILL.md:24` both add `:repl` | read |
| `QUICKSTART.md:119` | `jfr/dump-recording` | The function is `dump-recording!` (`profiling/jfr_profiler.clj:188`) | ran |
| `prompts/calva-repl-driven-dev.md:50` | "NEVER attempt to start or manage the REPL process yourself" | `app-repl/SKILL.md:20-47` tells agents how to start one. The prompt is 792 lines, has one commit (Feb 10), and no config loads it | read |
| `prompts/start-work.md:1` | take the next item from `plans/2026-11-07-improvement-review/00-overview.md` | The `next-plan` skill now surveys all 11 plan folders, and that review is about 700 commits old | read |
| `deps.edn:244-254` | `:repl-mcp` with `:git/sha "latest-sha"` | That isn't a SHA, and nothing uses the alias. `06-testing-build-tooling.md:196` flagged it on 2026-11-07 | ran (grep) |
| `plans/2026-11-18-zones-ux/00-overview.md:4` | "Nothing has been built yet" | The zones are built, and `plans/2026-11-19-zones/00-overview.md:5` supersedes this file | read |
| `plans/2026-11-16-output-runtime/00-overview.md:4` | "In progress" | Its own "Start here" says "All five phases are done (2026-11-17)" | read |
| `plans/2026-11-19-zones/01-model-and-routing-spec.md:4` | "Proposed" | Built (`00-overview.md:4`) | read |
| 102 files in `src/` (38) and `test/` (64) | 189 links like `plans/2026-11-18-vibe-mode/04` | They point into 8 deleted folders, and none gives a commit to find the file in. `24542dec` deleted the Shows plan today and broke 51 of these links in 33 files. It touched only `plans/`, which CI's `paths-ignore` skips | ran; e.g. `animation/pulses.clj:2`, `css/shows.clj:3` |

Apart from those gaps, what `44bf2a43` touched is current. What went stale is what nobody revisited: the January and February docs, `prompts/`, and the README path.

**Plans.** Five items are done or superseded but still present: the keyboard folder, output-runtime, zones, zones-ux, and `zones-needs/07-plan.md`. Together that is about 10,100 lines of Markdown, 51% of `plans/`. What keeps them alive is the hardware checks still owed. `plans/2026-11-25-manual-checks.md` (H1, steps 1 and 3) points back into those plans instead of carrying the steps itself.

**Precision.** Python prototypes of the check, run read-only, found 1 dead path (and 3 template false positives), no unknown alias in 72 `clj` commands, and 17 dead `alias/fn` names among 268 references. The rest of what the naive symbol scan flagged was noise from path-like tokens and the `fx` alias, so a real check must look only inside fenced Clojure code and take aliases from each doc's own `require` forms.

## 4. Cost and risks here

- Regex checks on Markdown are brittle: templates (`laser-show.x.y`, `<feature>`) and links broken across lines give false positives. Keep the scope narrow, with an allowlist.
- A docs-only commit can break the check unnoticed until the next code push. That's acceptable, because code changes caused most of the staleness (`7af183ee`, `7281c3ec`).
- Deleting a plan that code cites loses the reasoning behind that code, unless the link names a commit.
- An always-on janitor agent costs tokens, makes noisy diffs, and can't tell which plan is still the reference.
- Two full copies of the instructions (`AGENTS.md` and `copilot-instructions.md`) both load in VS Code Copilot and drift apart. Symlinks are unreliable on Windows, the main development OS.

## 5. Recommendation

1. **Fix loading (15 min).** Move `.github/copilot-instructions.md` to a root `AGENTS.md`, which OpenCode, Copilot and Antigravity all read, and leave a one-line pointer behind. In it, name the planning guide and the skills, and point `review-plan.md:31` at it. If the file must stay put, list it under `instructions` in `opencode.json` instead.
2. **One fix-up commit** for the table above:
   - delete `prompts/start-work.md`;
   - head `calva-repl-driven-dev.md` "Calva Backseat Driver only", or delete it;
   - delete `:repl-mcp`, or pin it to a real SHA.
3. **The mechanical check:** `test/laser_show/docs_test.clj` (**NEW**, about 150 lines), in the normal unit suite. It runs on every code push, which is when docs go stale, so it needs no new CI trigger. It fails when:
   - a backticked or linked repo path in the instruction files doesn't exist;
   - a `clj -M:`/`-T:` alias isn't in `deps.edn`;
   - an `(alias/fn` in a fenced Clojure block fails `requiring-resolve`, with aliases taken from the doc's own `require` forms;
   - a `plans/<folder>` link in `src/`, `test/` or `dev/` is missing and doesn't carry `@<sha>`.
4. **Add to rule 11:** "Before deleting a plan, grep `src test dev` for its folder. Rewrite each link as `<path>@<sha>` (the last commit that had it), or move the cited section into `docs/`." A script can fix the 189 links now.
5. **Plans (the user decides).** Copy the owed hardware steps into `manual-checks.md`, including the keyboard plan's `05` §8. Then delete the keyboard and output-runtime folders, `zones-ux/` and `zones-needs/07`, and set the zones spec's header (`01`) to built. When zones and output-drivers close, move their specs into `docs/` first: code cites `zones/01` 7 times and `output-drivers/01` 24 times.
6. **Occasional audit, no schedule.** A short `.opencode/commands/doc-audit.md` (**NEW**) runs the test, then checks what a script can't: the directory table, contradictions between harness files, and status headers. Run it when a plan's last phase merges.

## 6. Overlaps

- 03 counts the same dead plan links in `src/` (57). Step 4 makes its `git show` recipe mechanical.
- 02 also found the gaps in the Key Directories table.
- 05, 06, 07, 08, 09, 14, 16 and 19 each add lines to `copilot-instructions.md`, which OpenCode never loads. Do step 1 first, and keep the root file an index into skills and docs so it doesn't become the pile of guidance this review warns about.
