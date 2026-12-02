# 11. Code mode through the REPL

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d (cited files unchanged at d37a9449)
**Verdict:** KEEP   **Confidence:** High   **Effort if done:** S (≤ half a day); the test-REPL pilot is another S
**In one line:** Agents already get one eval path into the app and a helper library instead of micro-tools; fix the client's timeout and error output, delete `:repl-mcp`, default to an agent-owned REPL, and pilot focused test runs inside a test REPL.

## 1. The idea, for this repo

One nREPL eval into the running JVM, with helpers as plain functions there. An agent writes one script that reads state, acts, waits and checks, and gets a short answer back.

## 2. What already exists (file:line)

- Client: `.agents/skills/app-repl/nrepl_eval.clj:13-46`. One `eval` per call on the `.nrepl-port` port; prints out, err and values. The skill says batch forms, about 2 s a call (`app-repl/SKILL.md:49-59`).
- Library: 19 plorer helpers (`.agents/skills/plorer/helpers.clj:19-284`, table at `plorer/SKILL.md:71-91`). Any eval route works (`plorer/SKILL.md:26`).
- Guards: `start-test!` skips the startup scan, MIDI, OSC, gamepad, Link, the rig file and add-ons (`src/laser_show/app.clj:385-433`). "Ask first" (`app-repl/SKILL.md:113-116`, `plorer/SKILL.md:47,221-222`).
- No MCP server is configured in the repo. `:repl-mcp` (`deps.edn:244-254`) is the repl-mcp README's snippet, placeholder `"latest-sha"` included; that server offers 51 tools. It never resolved (nothing in `~/.gitlibs`). Flagged 2026-11-07 (`plans/2026-11-07-improvement-review/06-testing-build-tooling.md:196,284`), still there.
- Calva runs `(start)` on connect (`.vscode/settings.json:12`). `prompts/calva-repl-driven-dev.md` drives that REPL through Backseat Driver's 10 tools.
- OpenCode's Code Mode has no sockets, so it can't reach nREPL.

## 3. Evidence of need

- The pattern is in use. `debug-output/` holds 47 form files: `ux_35.clj` runs about 25 forms in one call, `p3_check_preview.clj` wraps render functions and watches the state atom. D4 moved Stream and Stop into "one script" with `finally` after a step-by-step session exhausted the heap (`plans/2026-11-19-output-drivers/02-phases.md:521`).
- Fresh JVMs are still the usual runner. Across 21 worktrees, `.cpcache` has 127 classpaths: 44 for one-off `-Sdeps` aliases (`:probe` 16, `:baseline` 4, `:mut`, `:dbg`, `:shot`, `:tour` …), 6 for app REPLs, 5 for the eval client. Each focused UI run (`targeted-ui-testing/SKILL.md:14-31`) pays a JVM start, a from-source load of the app (no AOT) and TestFX set-up. Not measured.
- No skill runs tests in a REPL, though it works on paper. `-main` calls `System/exit`, but `#'` reaches the private `execute` and isolation functions (`test/laser_show/test_runner.clj:118,178-208`). TestFX already starts after cljfx has started JavaFX: cljfx's `api.clj` calls `Platform/startup` on load, and `fixtures.clj:15` loads the app first. What's missing is the classpath: no `test` path or TestFX in `:dev`/`:repl` (`deps.edn:44-78`). That also breaks the `fire-drop!` tip in `plorer/SKILL.md:215`, since `testfx.clj:23-25` imports TestFX.
- Client gaps, read from nREPL 1.3.1's source. Each call gets a throwaway session, so `*e` is gone and an error arrives as a short message, no stack trace. The 120 s timeout (`nrepl_eval.clj:28`) is per message; when it fires the status is empty, `(every? #{"done"} nil)` is true (`:36`), and the script **exits 0** while the eval runs on. Nothing caps output: `(state)` (`helpers.clj:267-270`) prints the whole app state.
- Checked by running: `which` (no `bb`; `python3`, `node` present), the `.cpcache` count, `unzip -p` of the nREPL and cljfx jars, two web lookups. The rest is from reading.

## 4. Cost and risks here

- A persistent MCP eval (clojure-mcp's `:repl` profile, 3 tools) saves about 2 s a call, small next to an LLM turn. Each harness needs set-up, and the user's `(start)` REPL becomes a one-call target. Babashka isn't installed, and the skills also serve Windows (`app-repl/SKILL.md:59`), where only the JVM is known to be present.
- In-REPL tests can pass on stale definitions. Globals leak between runs (`test/integration/idn_hello_test.clj:15,29-30` registers DACs and never restores them). `with-app` remounts the app (`test/laser_show/ui_test/fixtures.clj:58-71`), so never in the user's REPL.
- `start-test!` doesn't stop a Scan click (`src/laser_show/views/components/rig_strip.clj:130`) or Stream. "Reuse a running REPL first" (`app-repl/SKILL.md:10-18`) plus Calva's `(start)` puts an agent in the hardware app by default. A text deny-list in the client would miss `(click! "#stream-btn")`.

## 5. Recommendation

1. Client (S): eval in a cloned session, closed after; send `:nrepl.middleware.caught/caught "clojure.repl/pst"` for traces; set `:nrepl.middleware.print/quota` (about 20 KB) and report truncation; on timeout say so, send `interrupt`, exit 2; accept the form on stdin. An nREPL-only client alias (an ad-hoc `:ne` one exists) would skip loading `dev/user.clj`.
2. Delete `:repl-mcp`.
3. Pilot (S): `clj -M:mac-arm:test-ui:test-ui-headless:repl`, `:repl` last so its `:main-opts` win. Leave out `:dev`; its renderer middleware (`docs/CLJFX_DEV_TOOLS.md:44`) isn't in CLI runs. Time one UI namespace twice there and once on the CLI. If it pays, add a public `laser-show.test-runner/run` (isolation, no exit) and a targeted-ui-testing step: reload edited namespaces, run in the REPL while iterating. CLI runs stay the evidence.
4. Safety (S): default to a REPL the agent started, in `start-test!`; use another only when the user says so. Start it with `-Dlaser-show.rig-file` and `-Dlaser-show.addons-dir` in temp folders, as the D2/D3 live pass did (`02-phases.md:444`). No deny-list. DEFER a loopback-only output switch; trigger: an agent scans or streams unasked, or agents run unattended against a REPL.
5. The Calva prompt says never start or manage the REPL (`prompts/calva-repl-driven-dev.md:50`), against the skill, and never mentions hardware. Point it at app-repl's "Ask first".

DEFER clojure-mcp. Trigger: agents still pick fresh JVMs after step 3, or sessions often pass 50 evals.

## 6. Overlaps

- 10: the REPL harness itself and watching output.
- 17: the Calva prompt; `.github/copilot-instructions.md:127-133` lists `(start)` with no warning.
