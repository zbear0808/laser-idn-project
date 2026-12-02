# Lane A as built: AGENTS.md, docs and deletions

**Branch:** `practices/a-instructions`, from `17e72eab` (`practices/integration`)   **Implements:** 17 §5 steps 1–2; the instruction lines of 01–11, 14, 16, 19, 20; 03's stale comments; the overview's theme-8 deletions; 06's README image move

## What was done

1. **Loading (17 §5.1, Q1).** `git mv .github/copilot-instructions.md AGENTS.md` as a pure rename (`git log --follow AGENTS.md` keeps the history), then a two-line pointer at the old path. OpenCode loaded the new file as soon as the move landed.
2. **AGENTS.md as an index** (156 lines; was 143). One line per rule, with the detail in the doc or skill it names:
   - Key Directories: all 22 entries under `src/laser_show/`; `backend/` streams through output drivers, IDN is `idn/` (17 §3). Dependency direction in one line (02 §5.3).
   - Conventions: kondo's new bans in one line (01 §5); the state-write and `SHORTCUT` prose shortened to pointers; the comment rule, saying it overrides "match the density" (03 §5.1); stale colour example replaced.
   - Development Commands: the kondo and `:reflection` commands, and the type-hint rule (04 §5).
   - Testing: UI regression reworded (focused tests locally, the full matrix on CI before the merge, a red run gets looked at, not re-run; 19 §5.2); seeded tests (08); the output walk with `OUTPUT_WALK_SEEDS=200` (09); speed claims and the scorecard (16); contact sheets (06).
   - Plans, Branches and Merging: the planning guide decides how much plan (05); a plan's live copy lives on its branch (13); integration branches merge through a PR (19 §5.1, Q2).
   - Parallel Agents (14 §5 items 1–5); Safety Stage: Ask First (20 §5.1, Q5); Outside Oracles (07 §5.3); REPL and the Live App (10, 11); Skills and Commands; Key Documentation.
3. **Stale items (17 §3).** README: the dead `backend/idn_stream.clj` link, the UI test list (now "one namespace per feature area", with `--list`). `docs/CSS_COLOR_SYSTEM.md` rewritten to the theme's real keys and accessors, and the `css/core.clj` docstring. `docs/PROFILING.md`: commands checked by running (below). QUICKSTART: `:repl` in the REPL commands, `jfr/dump-recording!`. `prompts/start-work.md` deleted; `prompts/calva-repl-driven-dev.md` headed "For Calva Backseat Driver only", its "NEVER attempt to start or manage the REPL" replaced by a pointer to app-repl's "Ask first". `:repl-mcp` deleted.
4. **03's stale comments**, comment and docstring only: `common/timing.clj:36`, `common/util.clj:17`, `events/handlers/chain.clj:7`, `animation/effects.clj:26`, `backend/streaming_engine.clj:166`, `idn/stream.clj:121` and `:361`, `backend/multi_engine.clj:56`, `views/tabs/projectors.clj:738` (the `:fx/key` itself unchanged), `css/core.clj:15`. The 8-bit claim was checked against `idn/output_config.clj:35-38`: `default-config` is 16-bit colour, 16-bit XY.
5. **Deletions (theme 8).** The LLM vision harness (`llm_agent.clj`, `cases/example_test.clj`, `driver.clj`, `runner.clj`), `.env.example`, `org.clojure/data.json` and the `:test-ui` `.env` comment. Grep first: nothing in src, test, dev, deps.edn, docs or the hidden config folders used them; the four files hold no `deftest`. The dead `:project/set-folder` handler, its `case` branch and the logging require only it used; nothing in src, test, dev or resources dispatches it, nothing builds `:project/*` keys at run time, and it had no tests.
6. **README image (06 §5.5):** `test-results/shows-library.png` → `docs/images/shows-library.png`, link fixed.

## Commits

| Commit | Subject |
|---|---|
| `d460bdcb` | docs(agents): move the agent instructions to a root AGENTS.md |
| `55208dd2` | docs(agents): leave a pointer to AGENTS.md in .github/copilot-instructions.md |
| `2afcb3f1` | docs(agents): every src directory in Key Directories, and which way requires go |
| `63d2109a` | docs(agents): kondo's new bans in one line, and a rule for comments |
| `65078a76` | docs(agents): lint and reflection commands, and type hints on the output path |
| `91d7f488` | docs(agents): focused tests locally, the full matrix on CI before a PR merge |
| `0b11e67a` | docs(agents): seeded tests, the output walk, speed claims and contact sheets |
| `f77c3734` | docs(agents): point at the planning guide; plans live on their branch; parallel agents |
| `2c4fd898` | docs(agents): the safety stage's ask-first list, and the outside-oracle fence |
| `8da5c63f` | docs(agents): REPL pointers and an index of the skills and commands |
| `ba6bda60` | docs(readme): link the IDN encoder where it lives; no UI namespace count to go stale |
| `2eb796f4` | docs(readme): move the Shows screenshot out of test-results/ into docs/images/ |
| `ca7f0bb5` | docs(profiling): commands that work, with a platform alias |
| `a1adaa67` | docs(quickstart): :repl in the REPL commands; jfr/dump-recording! and the recording it saves |
| `d9eefb69` | docs(css): describe the colour system the code has |
| `b84b9d05` | chore(prompts): delete start-work.md; the Calva prompt is for Backseat Driver only |
| `e777f2d5` | chore(prompts): the refactor prompt keeps why-comments |
| `fca15118` | chore(deps): delete the :repl-mcp alias |
| `58e6fe6b` | chore(test): delete the LLM vision harness |
| `830195cf` | refactor(events): delete the dead :project/set-folder handler |
| `f2a4653d` | docs(src): fix comments and docstrings that no longer match the code |
| `44193ac9` | docs(contributing): point at AGENTS.md for the conventions |
| `61244874` | docs(agents): say that short paths are under src/laser_show/ |
| `6d74a94b` | docs(agents): the app command starts devices, so it says ask first |

## Tests and checks run

- `clj -M:test-ui:mac-arm:test-ui-headless --list` after the harness deletion: exit 0, 491 tests in 49 namespaces.
- `laser-show.events.menu-file-handlers-test` and `menu-system-handlers-test`, which dispatch `:project/mark-clean`: 55 tests, 447 assertions, 0 failures. `laser-show.events.core-test` and `show-lock-test`, which run `:project/save`: 64 tests, 1012 assertions, 0 failures.
- kondo `--fail-level warning`: `events/handlers/files.clj` 0 warnings. The ten files with comment edits: 0 errors, 5 warnings, all the `:locking-suspicious-lock` ones already in `backend/streaming_engine.clj:232-362` (04 §3.3, lane C's cleanup); the file as it was at `HEAD` gives the same 5.
- The ten namespaces with comment edits load in one `:mac-arm:test-ui-headless` JVM.
- `deps.edn` reads as EDN after each edit (alias list printed).
- AGENTS.md: every backticked path exists at the repo root or under `src/laser_show/`, except the ones other lanes add (`test-resources/idn-reference/`, `test-resources/reflection-baseline.edn`).
- Profiling, in `:mac-arm:dev` JVMs: `fp/print-stats`, `async-profiler/profile-alloc!` and `profile-section!` resolve to nil; `fp/get-recent-stats` works; `(ap/profile-cpu! 1)` throws "Profiler is not active"; `prof/profile-for` works for `:cpu` and `:alloc`; `ap/list-profiles` returns `[]` while the flamegraphs sit in `./profiling-results/clj-async-profiler/results/`; `ap/print-status` says "Profiling active: YES" with the profiler stopped; `jfr/dump-recording!` returns nil under `:jfr` with no `start-recording!`, and saves a file after `start-recording!`. Not run: `prof/profile` with a body, `prof/serve-ui`, the other `jfr-*` wrappers.
- Red-first: nothing here changes reachable behaviour (docs, comments, dead code, unused tooling), so no test was written first. The dead handler only logged an error for an event nothing sends.

## Deviations, and why

- `idn/stream.clj`: besides `:121` and `:361`, fixed `:96` and `:113` (the same VOID-era trailing comments, doubled up) and `:406` (the same 8-bit claim in `frame->packet`). Comment-only, same file, same stale items.
- `docs/PROFILING.md`: running the commands found more broken than 17 listed. `profile-cpu`, `view-flamegraph` and `profiler-status` don't work either, so the guide calls clj-async-profiler directly and says which wrappers to avoid. It also drops the unmeasured "low overhead" (16).
- QUICKSTART: renaming to `dump-recording!` alone would still not work under `:jfr`, so the steps say how to save that recording (Mission Control, `jcmd`) and how to record from the REPL.
- `docs/CSS_COLOR_SYSTEM.md`: the palette tables named grays that no longer exist and "legacy aliases" that were deleted, so the whole doc was rewritten to the code, not only the 15 accessors. Hex values now live only in `theme.clj`.
- Not in the task list, done because they are small and in this lane's files: `prompts/refactor-clojure-file.md` item 10 ("Minimize comments") follows the comment rule (03 §2 points at it); CONTRIBUTING.md points at AGENTS.md (17 §3's `review-plan.md:31` row).
- AGENTS.md writes commands with a `<platform>` placeholder instead of `:win` plus a note, as the shared brief does.
- 06 §5.4's `LASER_SHOW_VISUAL` tour isn't named in AGENTS.md: the index points at the `targeted-ui-testing` skill (lane B), and the tour's plan link is in lane F2's file.
- `ca7f0bb5`'s message was amended before anything else landed on it, to say which profiling commands were run and which were only read.

## Requests for other lanes

- **B, `.opencode/commands/review-plan.md:31`** (17 §5.1): replace "First skim README.md, CONTRIBUTING.md and docs/ for conventions." with "First read AGENTS.md for the conventions, then docs/ for your area."
- **B, `targeted-ui-testing` skill, step 6 and "Do not treat a focused pass as sufficient completion"** (19 §5.2), to match AGENTS.md: "While you work, run focused tests locally. The full UI and unit matrix runs on CI before the merge (a PR for integration branches); a red run gets looked at, not re-run. Whoever integrates runs the full suites once on the merged tree." AGENTS.md also sends agents there for the contact sheet (06 §5.3-4): "A change to `src/laser_show/animation/`, `routing/`, `services/frame_service.clj` or an effect: sheet a cue before (on master) and after with `laser-show.test-support.contact-sheet/cue-sheet!`, read both PNGs, and name them in the as-built note. `LASER_SHOW_VISUAL=1 clj -M:test-ui:<platform>:test-ui-headless timeline-screenshot` writes the timeline tour."
- **B, the docs test:** AGENTS.md uses the placeholders `<platform>`, `<AREA>`, `<n>`, `<ns>`, `<test>` and `<reason>`, and writes `src/` paths short, relative to `src/laser_show/` (its intro says so). Tokens such as `fx/sub-ctx` and `KeyCode/CONTROL` are vars and fields, not paths.
- **C, `ai-code-review.yml`** (Q3): the Gemini review should read `AGENTS.md`; `.github/copilot-instructions.md` is only a pointer now.
- **C, `deps.edn`:** deleting `:repl-mcp` rewrote the file's last lines (`:build` now ends `:ns-default build}}}`). If `:reflection` was appended at the end, keep it and drop `:repl-mcp`.
- **C, the TODO check:** AGENTS.md says "CI fails a TODO, FIXME, XXX, HACK, "workaround" or "for now" comment in `src/` that cites no plan or finding id". With `files.clj:30` deleted, `src/` has none.
- **F1, `app-repl` skill, "Reuse a running REPL first"** (11 §5.4), to match AGENTS.md: "Start your own REPL by default, in test mode (`start-test!`). Use a running one, such as the owner's Calva REPL, only when the owner says so." AGENTS.md also says `start-test!` runs no show clock and names `laser-show.services.show-clock/start!` (10 §5.1), and calls `laser-show.output-watch/watch!` "loopback, bounded".

## Left for others

- **No lane owns these, found while checking PROFILING.md:** `dev/user.clj`'s wrappers `profile-cpu`, `profile-alloc`, `profile-section!`, `view-flamegraph`, `profiler-status`; `profiling/async_profiler.clj:64` calls the `profile` macro with a local symbol (it profiles nothing); `get-results-dir` (`:78`, and the `profile-cpu!` docstring at `:48`) names the wrong folder; `print-status` treats `prof/status`'s string as true; the namespace docstring names `profile-alloc!` and `profile-section!`, which don't exist.
- `idn/output_config.clj:56-61`: `make-config`'s docstring says the colour depth defaults to 8, but the 0-arity returns `default-config` (16/16). Not on this lane's comment list.
- `css/theme.clj:28` says "4 grays"; `base-colors` has 5.
- `README.md:86` links into `plans/2026-11-25-rekordbox-cdj-sync/`, which rule 11 deletes when that plan is done.
- `.gitignore` still ignores `.env`; harmless, and not this lane's file.
- From 17: the 189 dead plan links and the stale plan status headers (after the lanes, Q4).
