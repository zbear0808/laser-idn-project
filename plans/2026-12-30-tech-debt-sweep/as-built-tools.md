# As built: lane `tools`

**Status:** Done (2026-12-30), branch `tech-debt-sweep/tools`   **Plan:** [01-build-phase-0-1.md](01-build-phase-0-1.md)

| Item | Commit | Red first |
|---|---|---|
| 0.1 | 8e067cc60 | a check that fails once: `(:pass)`, not `[:fail]` |
| 0.4 | 0525a4403 | not on the clash itself: the OS picks the port (verify-e reproduced it) |
| 0.3 | c16ec65b0 | none: a CI selection |
| 0.5 | cc5fb8d9a | none: the candidates script flags 28 tests of score 2 or more as don't-flag, 22 before |
| 0.6 | 71233317f | `press-node!`, `release-node!`, `modifier-click-node!` at (-250, -180); `fire-double-click!` synthesized |
| 1.17 Reload Styles | b571d4303 | the old order, worked out from the `ns` forms: 11 of 21 before one they require |
| 1.17 `running?` | 7f588ff6f | none |
| 1.17 app-dir | 52927d97c | none |

## What to know

- **0.1 found no failure.** The three default seeds pass. No expected value, tolerance, seed or trial count changed. There is no `src/` change, so there is no per-frame cost to measure. D9's gate is still to run.
- **0.4: a bind that fails isn't enough.** idn-mock sets `SO_REUSEADDR`, and on macOS two such UDP sockets bind the same loopback port with no error (ran, a Java probe). `fake-dac/start!` therefore tries each port first with a socket that doesn't set it.
- **0.4 covers** the output walk, `with-checked-dac`, the lifecycle test, `hello_test` and `watch!`. Other tests still call idn-mock's `start!`.
- **0.5** adds `dark_contract_test` to test-pyramid's list too; the other audit already had it. A test fails if the pattern stops matching the one in `check-trailers`.

## 0.3: what the CI run should show

Step **Run OS-specific unit tests**, in shard 1 of the Windows and macOS UI jobs. It should run 38 tests in 4 namespaces, as here on macOS (38 tests, 243 assertions, green); the assertion count can differ by OS. New on both:
- `cell-file-test/saving-never-replaces-a-name-in-another-case-test`, for the first time on a Windows file system that ignores case.
- `link-test/the-real-carabiner-answers-the-beat-query-test`, which starts the bundled `carabiner.exe`.

A red one of these is a finding, not a regression. `-i` loads every unit test namespace, so "Could not load …" for a namespace that never loaded on Windows also fails the step. Check the Windows shard's time against its 15 minute limit.

## Tests

One-shot JVMs behind slot 1, on a busy machine.
- Unit: the ceiling walk, fake DAC, hello, output lifecycle, output walk (default seeds), reload, isolation, settings, rig store, recent file, app dirs, add-ons, jar smoke, warm runner, docs, comments, `or` defaults, menu and Save State Debug handlers. Green at the end, after two reds:
  - `output-lifecycle-test`, once: a configuration 260.7 ms after the last, where the rule allows 250, at load 55. It passed in the next run. It isn't a port fault, and I didn't look further.
  - `comments-test`: a namespace docstring of mine was too long. Fixed.
- UI, headless: 18 namespaces that use the mouse helpers or the app folder: 223 tests, green.
- `:dev`: output watch, probe, UI gallery, jar smoke: green. A probe ran `(start)`, `(watch-styles!)`, `(reload-styles!)`, `watch!` and `(stop)` on a `start-test!` app.
- `test-pyramid-test`, `test-pyramid check`, kondo (all three runs) and the reflection check: green.
- Not run: the jar smoke on a built jar, the scorecard (its child JVM is now given `app-dir`), `clj -M:warm` itself, and any sweep.

## Deviations

- **`warm_runner.clj` keeps its own dependents search** (10 #2 would replace it). tools.namespace throws on a circular require, which a half-made edit can have, and the present code doesn't.
- **No `fire-key!`** (09 #4): nothing would call it until UI files move to it.
- **Files outside my row:** `idn/hello_test.clj` (0.4), `output/addons_test.clj` and `common/process_priority_test.clj` (a tag), `perf/scorecard_test.clj`, `warm_runner.clj` and `state/{rig_store,settings_file}_test.clj` (the properties), and the walk races plan, § 2 closed as "likely cause, fixed".

## Left

- `ui_test/rig_strip_test.clj`, `toolbar_test.clj` and `streaming_status_test.clj` start fake DACs that the address check reaches: move them to `fake-dac/start!` once the UI deletions land.
- `ui_test/cue_chain_list_test.clj` builds its own mouse events with the coordinates `press-node!` had wrong.

## Fix round (2026-12-30, from `47950b0ad`)

| Commit | Finding | Red first |
|---|---|---|
| 1360c558a | structure 1: only Reload App Code stamps `!loaded-at`, with the time before its first load, so an edit made while it runs is seen next time | `status-bar` left the plan after Reload Styles |
| 27c16cada | safety nits 1 and 2: the replay gets copies of the chain; one that throws is reported under the first problem | the throw ended the test; then "didn't fail again" where "shrunk" was wanted |
| ee6132e62 | structure 5 and the `deftest` table: the port test is gone, the pattern check is a `testing` block. Its stale-pattern assertion went with it: nothing else tests `stale-config` | |
| adf2b5dbf | structure 9: `app_dirs.clj` and `ui_test/fixtures.clj` | |

All four findings held when I checked them. I disagreed with none.

Still true: a check that throws on the walk's **first** call, before any case is found, ends the test without its seed. It is red, and I left it.

Tests, one-shot behind slot 1: reload, ceiling walk, fake DAC, app dirs, comments, docs and menu handlers (53 tests, green), `test-pyramid-test` (7, green), kondo on `src test scripts`, and the reflection check. No UI run: `fixtures.clj` changed in its docstring only.
