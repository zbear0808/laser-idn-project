# Agent tooling: quick wins (T9)

**Status:** Proposed (2026-12-04)   **Last verified against:** 6cc63379
**Depends on:** none   **Supersedes:** none   **Related findings:** ~/oc-history-analysis/FINDINGS.md T9; tech-debt/13 (branch `tech-debt/plan`)

## Start here
Tier 1: config and doc lines, no app code. Seven items checked against the opencode history (29,299 shell calls, 11-11 to 12-04) and the repo today. Two need a change in the repo (headless unit JVMs; three doc lines). Two are machine config for the owner. Three are already fine or owned by another plan. Next is the owner's answers to the questions at the end. The build is one commit (§ Final plan, steps 1 to 4).

Prototypes and data: `~/oc-history-analysis/proto/quick-wins/` (`dump.py` writes `bash.json`, every shell call; `java.py`; `cb_probe.clj`, `cb_restore_probe.clj`; `kondo-wt/`, a scratch copy of the repo; `zdot/`, a sandbox `ZDOTDIR`).

## Problem, evidence, current behaviour, verdict per item

### 1. JAVA_HOME: already fine; delete the skill's exports
- **Evidence:** 21 outputs say "Unable to locate a Java Runtime". 4 are real `clj` failures, all on 11-11 to 11-13 (ses_e3198c52, ses_e318a700, ses_e27c7492, ses_e27c76ca). The other 17 are agents probing `/usr/libexec/java_home -V`, 10 of them on 11-23 from planners checking the JDK. Since 11-14, 5,500 `clj` calls ran without an export and none failed on Java: 1,964 of them on 12-01 to 12-04. 429 calls in that week still pasted the export.
- **Today:** OpenCode.app's environment has `PATH` and `JAVA_HOME` (`ps eww`), and Claude Code's shell snapshot has the JDK on `PATH`. `clojure` finds Java with `type -p java` before it looks at `JAVA_HOME` (`/opt/homebrew/bin/clojure:177`), so `PATH` is what counts. A really clean shell fails: `env -i HOME=$HOME PATH=/usr/bin:/bin:/opt/homebrew/bin zsh -c 'java -version'` gives "Unable to locate a Java Runtime". No agent harness runs that way.
- `.agents/skills/app-repl/SKILL.md:57` says "Agent shells don't load `~/.zshrc`, so set both yourself", and `:77` says the same. That's false today. It is why the exports at `:41-42` and `:80-81` keep getting pasted, and it also feeds the 31 briefs that paste JAVA_HOME (T4).
- **Prototype:** a sandbox `ZDOTDIR` with the two lines in `.zshenv` makes the clean `env -i … zsh -c` run Java 25 and `clojure -M -e` (25.0.5.0.3).
- **The `java_home` symlink:** nothing in the repo calls `java_home`, apart from one optional recipe in `docs/MACOS_SETUP.md:60-62,79`. Its only cost is a probe that fails once. Don't add it.
- **Verdict:** a skill edit (step 3). Moving the lines to `~/.zshenv` is optional for the owner.

### 2. `deps.edn:239` lint comment and `dev/cljfx`: owned by tech-debt/13
- `deps.edn:239` says `--lint src test dev`. `AGENTS.md:79` and CI (`build-and-test.yml:74`) say `src test`. 62 lint runs included `dev`, and 9 of them printed the vendored `dev/cljfx/dev/help.clj`'s 8 errors. The latest was 12-04 (ses_dbec4b45).
- `plans/2026-12-04-tech-debt/13-lint-gates.md` (branch `tech-debt/plan`, § 8 phase 2, lane `tech-debt/13-kondo`) already fixes `deps.edn:239` and `AGENTS.md:79`. It also excludes help.clj and adds a separate `dev/` lint step.
- **Verdict:** don't duplicate it. If 13-kondo isn't scheduled soon, the comment alone could change now (one line), but 13 rewrites it anyway.

### 3. Stale kondo cache: one line in AGENTS.md
- **Evidence:** in 5 sessions an agent diagnosed a false lint error as kondo's stale cache: ses_e0f2c125 (twice: "Unresolved var: ui/mouse-click!"), ses_e09c30be ("the 2-argument `reactions` from before 4b"), and ses_df51c32a ("`start-test!` is called with 2 args but expects 0 or 1"). Each cost 1 to 2 calls.
- **"Fresh worktrees" is the wrong diagnosis.** A new `git worktree add` has no `.clj-kondo/.cache` (`.gitignore:23-25`). None of the 11 agent-tooling worktrees has one, and with no cache a lint of some files can't report another file's vars. The false errors come from a cache older than the code: a checkout or worktree that was reused across merges, cherry-picks or branch switches.
- **Reproduced** in `kondo-wt/`. A full lint warmed the cache (25.5 s of linting, 33 s wall, at load 7). Then I added `util/new-helper2` to `src` and a call to it in a test, without re-linting `src`:

  | Command | Result |
  |---|---|
  | `--lint <test>` | `error: Unresolved var: u/new-helper2` (false) |
  | `--cache false --lint <test>` | 0 errors (misses real cross-file errors too) |
  | `--lint <test> src/…/util.clj` | 0 errors, and the cache is refreshed |
- **Verdict:** one line (step 2b).

### 4. zsh quoting: machine config; clj argument order: one doc line
- **OpenCode:** 42 "no matches found" failures (an unquoted `--include=*.clj` and the like), all on 11-11 to 11-18. From 11-19 on, the same unquoted pattern ran 902 times with 0 failures, so OpenCode's shell stopped failing on an unmatched glob. Only 2 other zsh errors since: an unsplit `$FILES` (ses_e0a1a1d2) and an "invalid subscript" from `$s\$` (ses_e08a4469, ses_dbec4b45). That isn't enough for an AGENTS.md line.
- **Claude Code (the Paseo fleet) still fails:** 10 "no matches found" in the 8 sessions of `~/.claude/projects/-Users-zubair-…-laser-idn-project/`, all today. This session hit it as well (`grep … --include=*.md` gave `(eval):1: no matches found`). Its snapshot copies the interactive shell's `setopt` state (`snapshot-zsh-*.sh:6-7`) and never turns `nomatch` off.
- **Prototype:** a sandbox `.zshrc` with `setopt nonomatch` passes `--include=*.md` through as written.
- **Verdict (owner's machine):** add `setopt nonomatch` to `~/.zshrc`. Agents don't need an AGENTS.md line about quoting.
- **`-J` after `-M`:** 3 real failures, where clojure.main read `-J-…` as a file: ses_dc035f2a (12-03), ses_dbf0211e and ses_dbe14873 (12-04). Two are frame-copying probes, and `plans/2026-12-04-frame-copying/00-overview.md:394` says "run … with `clj -M:mac-arm:dev -i <file>`; add `-J-XX:-DoEscapeAnalysis …` for counts", so the flag gets appended after `-M`. Every other doc already puts `-J` first (`SKILL.md:46`, the probe headers under `research/`).
- **Verdict:** rewrite that one line (step 4). No AGENTS.md line, for 3 one-retry failures.

### 5. Clipboard: make unit JVMs headless; a lossless fixture is optional
- **The incident** (ses_dfed836d, 11-21): "a red-first test run overwrote this Mac's real clipboard (the unit handler tests, run against the old code)". At a38ea43 the handlers wrote the clipboard themselves. They are pure now (the kondo ban in `events/handlers/`), and every unit test of a copy event calls the handler directly with no dispatch: `grid_handlers_test`, `list_handlers_test`, `step_grid_handlers_test`, `menu_handlers_test`, `rekordbox_import_handlers_test` and 4 more. That path is closed.
- **The only places that touch the OS clipboard:** `events/core.clj:499-508` (`put-system-clipboard-text!`, `system-clipboard-text`), behind `:clipboard/write` and `:clipboard/read` (`core.clj:516-552`, registered at `:1275-1276`). The writers are `grid.clj:171`, `effects.clj:65`, `list.clj:265,290`, `step_grid.clj:367` and `rekordbox_import.clj:217`. In tests, only `ui_test/clipboard_test.clj:23-37` touches it directly.
- **Which JVM reaches the Mac pasteboard.** Loading `cljfx.api` starts JavaFX (`cljfx/api.clj:89-90` in the jar, `Platform/startup`), on the native platform unless `-Dglass.platform=headless` is set. A read-only probe (`cb_probe.clj`) shows the difference:

  | JVM | `Clipboard/getSystemClipboard` | `hasString` (the Mac pasteboard holds text) |
  |---|---|---|
  | `-M:mac-arm` (as `:test`, `:test-integration`, `:test-timing`, a visible `:test-ui` or REPL) | the Mac pasteboard | `true` |
  | `-M:mac-arm:test-ui-headless` | `HeadlessPlatformFactory$HeadlessSystemClipboard`, in memory | `false` |

- **Paths that can still reach the real pasteboard:**
  - **P1:** any unit or integration test that one day runs a copy through `events/dispatch!`, because `:test` (`deps.edn:166-185`) is native locally. Locally that is 2,116 unit runs, 771 of them in the last week.
  - **P2:** a visible UI run (dropping `:test-ui-headless`, as `AGENTS.md:96` allows): `step_grid_test.clj:558` and `:710` (`#step-grid-copy`) and `setup_dialogs_test.clj:351` (`#chain-copy-selection`) copy with no restore. Agents ran UI or REPL JVMs visibly 12 times out of 1,282.
  - **P3:** `clipboard_test.clj:28-37` puts back text only, and it `.clear`s the clipboard when it held no text, so a copied image or file is wiped.
- **CI already runs unit and integration tests headless:** `clojure -M:linux:test:test-ui-headless` and `-M:linux:test-integration:test-ui-headless` (`build-and-test.yml:275,278`). `:reflection` (`deps.edn:254-256`) also bakes the flags in.
- **Prototype:** I ran `output-thumbnail-test` and `state.core-test` both ways: 14 tests and 262 assertions pass either way, and the `CVDisplayLink` stderr lines drop from 4 to 0. That noise is real: 671 history commands carry a `grep -v CVDisplayLink`. I also checked a lossless snapshot and restore of the clipboard, headless: it round-trips text plus HTML, and an empty clipboard.
- **Verdict:** build step 1. It closes P1, matches the local runs to CI, and drops the noise. Step 5 (P2 and P3) is about 10 lines; build it only if the owner watches UI tests (question 2).

### 6. cljfx source from the jar: one line in AGENTS.md
- **Evidence:** 311 shell calls read cljfx out of its jar, in 71 sessions; 488 calls read any library jar. 94 calls just located the cljfx jar (219 for any jar in `~/.m2`, 124 of them with no read in the same call). 14 reads failed. Usually `find … -name "cljfx-1.10.6*.jar" | head -1` picked `cljfx-1.10.6-jdk11.jar`, which holds only `cljfx/jdk/platform.clj`; or the file is in another jar (`cljfx/dev/…` is in `io/github/cljfx/dev`).
- **Replay:** I took the 15 files agents read most (`api.clj` 108 times, `lifecycle.clj` 55, `event_handler.clj` 41 …). 13 are in `cljfx-1.10.6.jar`. The other two, `cljfx/jdk/platform.clj` and `cljfx/dev/definitions.clj`, are exactly the two jars the new line names. With the line, the 94 locate calls and the 14 failures shouldn't happen. That saving is *unverified* until agents use it.
- **Verdict:** one line (step 2c). Not a helper script, and not extracted sources: they break on a version bump and need upkeep.

## Critique and bloat check
- The repo gains about 4 config lines and 3 doc lines, and loses 6 lines from the skill. No new scripts or namespaces. Step 5, if built, is net -4 lines.
- Step 1 changes how every local unit run starts. CI shows the suite passes headless on Linux, but nobody has run it headless on macOS or Windows. The integrator runs the full unit suite once (step 6). `:test-timing` stays native: CI doesn't run it, and software rendering could shift its timings.
- I didn't add an AGENTS.md line for quoting or `-J` order: the failures are too rare, and the quoting one is a harness setting that a line wouldn't fix. The `java_home` symlink, a "lib source" script and a sources folder are all dropped.

## Final plan
1. **`deps.edn`** (`:test` `:jvm-opts` at `:168-170`, `:test-integration` at the same place in its map). Add `"-Dglass.platform=headless" "-Dprism.order=sw" "-Djava.awt.headless=true"`, with a comment line saying why: cljfx starts JavaFX when it loads, a native JVM reaches the Mac pasteboard and prints CVDisplayLink lines, and CI runs the suite headless. Leave the CI steps as they are; their `:test-ui-headless` becomes redundant but does no harm (T8).
2. **`AGENTS.md`:**
   - a. No change at `:79` (tech-debt/13 owns it).
   - b. Add under Development Commands: "Linting some files reads the rest from `.clj-kondo/.cache`, which can be older than the code after a merge or a branch switch: an error in code you didn't touch means lint `src test` again."
   - c. Add under REPL and the Live App, next to `(help :label)`: "A library's source is in its jar: `unzip -p ~/.m2/repository/cljfx/cljfx/<v>/cljfx-<v>.jar cljfx/api.clj` (`unzip -l` lists it; `<v>` from `deps.edn`). The `-jdk11` jar holds only `cljfx.jdk.platform`, and `cljfx.dev` is in `~/.m2/repository/io/github/cljfx/dev/`." Keep the jar-internal paths inside a span with `~` or `<`, so `docs-test/instruction-paths-exist` skips them.
3. **`.agents/skills/app-repl/SKILL.md`:**
   - Delete `:41-42` and `:80-81`.
   - Rewrite `:57` as "Java 25 or newer must be the `java` on `PATH` (`java -version`). On this Mac agent shells already have it; if not, `export PATH="/opt/homebrew/opt/openjdk@25/bin:$PATH"`."
   - Shorten `:77` to "Run it from the repo root, with Java as for a REPL:".
   - Keep the PowerShell lines `:88-89`: no Windows shell is known to have Java on `PATH`.
4. **`plans/2026-12-04-frame-copying/00-overview.md:394`:** "run from the worktree root with `clj -M:mac-arm:dev -i <file>`, or `clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -M:mac-arm:dev -i <file>` for counts". The main checkout has uncommitted edits to this file, so the frame-copying owner makes the change.
5. **Optional (question 2), `test/laser_show/ui_test/fixtures.clj:60` `with-toolkit`:**
   - On a non-headless platform only, take the clipboard's every content type (`getContentTypes`, then `getContent` for each) before the namespace, and put it all back after (`.clear` when it was empty).
   - Delete `clipboard_test.clj:22-37`'s `keep-os-clipboard`, and its use at `:40` (leaving `fixtures/with-app`). `os-text` and `set-os-text!` stay.
   - No NEW namespace: two private fns in fixtures.clj.
6. **Checks:**
   - `clj -M:mac-arm:test -n laser-show.backend.output-thumbnail-test 2>&1 | grep -c CVDisplayLink` gives 0.
   - The full unit suite `clj -M:mac-arm:test` and `clj -M:mac-arm:test-integration`, once, on the integrated tree.
   - `clj -M:dev:mac-arm:test -n laser-show.docs-test` (`instruction-paths-exist`, `doc-code-names-resolve`).
   - `clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.clipboard-test`.
   - If step 5 is built, the owner runs one visible `-n laser-show.ui-test.step-grid-test` and checks that `pbpaste | md5` is the same before and after.
7. **Owner's machine (not in the repo):** add `setopt nonomatch` to `~/.zshrc`, then check that `echo --include=*.md` in a new Claude Code agent shell prints it as written. Optionally, move `~/.zshrc:5-7` to `~/.zshenv`, then check that the `env -i … zsh -c 'java -version'` above prints 25.

## Alternatives considered
- **Moving JAVA_HOME to `~/.zshenv` as the main fix:** no harness needs it today. It's kept as an optional step for the owner, not a repo change.
- **A `java_home` symlink (sudo):** it only helps probes. Dropped.
- **An AGENTS.md line "quote globs; `-J` before `-M`":** OpenCode's glob failures stopped on 11-19, Claude Code's are fixed by one `setopt`, and `-J` order failed 3 times. Dropped.
- **`--cache false` in the lint command:** it hides real cross-file arity errors in partial lints. Dropped for the AGENTS.md line.
- **Clipboard: `with-redefs` of `put-system-clipboard-text!` in every UI fixture:** it would also mock away what `clipboard_test` tests. Headless is already isolated, so only visible runs need anything (step 5).
- **cljfx sources: a helper script, or sources extracted into a gitignored folder:** both have upkeep on a version bump, and agents already read jars fine once they know the path. Dropped.

## Interfaces with other topics
- **T4 agent-defs:** briefs stop pasting JAVA_HOME (31 did) once step 3 lands.
- **T5 test-output:** after step 1, unit output has no CVDisplayLink lines, so their summariser needn't filter them.
- **T6 machine-load:** headless unit JVMs open no Dock icon and no window-server connection. Whether that lowers load is *unverified*.
- **T8 ci-tools:** CI's `:test:test-ui-headless` becomes redundant, but stays as it is.
- **T11 skills:** owns the other AGENTS.md lines, so the two lines in step 2 merge with theirs. The `setopt` is machine config, not a skill.
- **tech-debt/13:** owns `deps.edn:239`, the `dev/` lint, and the help.clj exclusion.

## Questions for the owner
1. Should unit and integration runs be headless locally, as on CI (step 1)? You'd lose nothing visible: no window opens in them today, only a Dock icon.
2. Do you ever watch UI tests in real windows? If so, build step 5, so a run gives back your clipboard, images included.
3. Will you add `setopt nonomatch` to `~/.zshrc`, and move the Java lines to `~/.zshenv` (optional)?
