# Lane C as built: kondo, reflection and CI gates

**Status:** Done (2026-12-01), branch `practices/c-gates` off `practices/integration` (`17e72eab`, master `41a7a5ec` plus the review)   **Implements:** 01 §5; 02 §5 (with `djlink/` and `rekordbox/`); 04 §5; 14 §5.5's `:redefined-var`; 03 §5.3's tripwire; the trailer step of 07 §5.3 and 20 §5.2; 06 §5.2's CI upload; Q3

## What it does now

- `clj -M:kondo --lint src test --parallel --fail-level warning` passes with 0 errors and 0 warnings, and CI's lint job runs exactly that. 01's five bans and 02's four boundaries are kondo errors whose messages name the replacement; `:redefined-var` is an error.
- `clj -M:<platform>:reflection` (`test/laser_show/reflection_check.clj`, about 7 s here) fails on any reflection or `case` performance warning in the output path, any boxed-math warning, any other file over its count in `test-resources/reflection-baseline.edn`, and a namespace that doesn't load. CI runs it before the unit tests.
- The lint job fails on a TODO, FIXME, XXX, HACK, "workaround" or "for now" `;` comment in `src/` that cites no plan or finding id.
- `.github/workflows/commit-trailers.yml` fails a commit that changes the IDN oracle without `Oracle-change:`, and warns on one that changes the safety stage without `Safety-reviewed:`.
- A failing unit job uploads `test-results/`. The Gemini review gets `AGENTS.md` as its review rules.

## Counts, before (41a7a5ec) and after

**kondo, as CI ran it** (`--fail-level error`, the old config):

| Linter | Before (src / test) | After |
|---|---|---|
| `:unused-namespace` | 8 (4 / 4) | 0 |
| `:locking-suspicious-lock` | 5 (5 / 0) | 0 |
| `:unknown-map-key` | 4 (0 / 4) | 0 |
| `:redefined-var` | 3 (0 / 3), warnings | 0, now an error |
| `:redundant-let` | 1 (1 / 0) | 0 |
| `:duplicate-require` | 1 (0 / 1) | 0 |
| **Warnings** | **22**, the same 22 as 04 counted at `d37a9449` | **0** |
| Infos (`:redundant-primitive-coercion` 6, `:redundant-nested-call` 1, `:redundant-ignore` 1) | 8 | 7 (the ignore went) |
| Errors | 0 | 0 |

**Linters that were off**, now on:

| Linter | Findings at 41a7a5ec (src / test) | Now |
|---|---|---|
| `:unused-import` | 13 (11 / 2), one of them new with the CDJ code (`input/djlink.clj` `DeviceUpdate`) | 0: all 13 removed, plus `preview.clj`'s `StringConverter` once its last user went |
| `:unused-private-var` | 13 (10 / 3) | 0: 11 deleted, 2 excluded (below) |
| `:redundant-fn-wrapper`, `:redundant-call`, `:redundant-let-binding`, `:used-underscored-binding` | 0 | 0 |
| `:unused-binding` | not counted | still off, as 04 says |

**Reflection**, one JVM loading all 280 `src/` namespaces headless with `*warn-on-reflection*` bound (as 04 §3 did, plus tools.namespace for the two reload namespaces; 280 loaded, 0 failed):

| Hot file | Before | After |
|---|---|---|
| `animation/safety.clj:60` (every frame with a safety zone) | 4 | 0 |
| `idn/hello.clj` | 11 | 0 |
| `idn/driver.clj:216` | 1 | 0 |
| `idn/stream.clj:490` | 1 | 0 |
| `backend/streaming_engine.clj:707` | 1 | 0 |
| `output/addons.clj:234,486` | 2 | 0 |
| **Output path** | **20** | **0** |
| Other files (the baseline) | 102 in 23 files (100 reflection, 2 `case`) | 102 |
| **Total** | **122** | **102** |

04 counted 124 at `d37a9449`: `events/` dropped from 10 to 8 when master rewrote the file chooser effect with hints. Boxed math: 0 before and after (only files that opt in print it).

**New in `djlink/` and `rekordbox/`** (and their runtime, `input/djlink.clj` and `input/djlink_sim.clj`): no reflection warning, no kondo warning, no TODO-type comment, no boundary finding. Once the new rules were on, they had one unused import (`DeviceUpdate`) and one `Thread/sleep` (`input/djlink.clj:461`, exempted below).

## What was done, by task

1. **Measured** on this base (the counts above).
2. **Hot-path hints** (04 §5.1), no behaviour change:
   - `safety.clj` `rect`: the destructured locals are rebound as primitive doubles, as `in-rect?` and `clip` already do. It carries `Safety-reviewed: type hints only, no behaviour change (agent practices 04)`.
   - `hello.clj`: arglist return tags on `create-udp-socket` (`^DatagramSocket`) and `wrap-channel-message` (`^bytes`, which also fixes `driver.clj:216`); `^bytes` on `parse-packet-header` and `send-to-dac!`; `^InetAddress` on the three logged reply addresses; `(int port)`. That last one throws for a nil port, which reflection had turned into an unbound socket; no caller passes one.
   - `stream.clj` `(int offset)`; `streaming_engine.clj` `thread-name` returns `^String`; `addons.clj` typed arrays for the `URLClassLoader` ctor and `Files/copy`, and `uncached-jar-handlers` tagged with its interface.
3. **Reflection check:** adapted from 04's sketch. Namespaces come from `file-seq`. The baseline is keyed by resource path and sorted. A file below its count prints "Lower the baseline: …" and the check still passes. The `:reflection` alias sits right after `:kondo`; it adds `test` and the headless JVM options, and no dependency.
4. **kondo** (`.clj-kondo/config.edn`):
   - **01's bans.**
     - `cljfx.api/on-fx-thread` and `cljfx.platform/on-fx-thread`.
     - In a `handlers` group (`^laser-show\.events\.handlers\.(?!input-mapper$)`): `slurp`, `spit`, `future`, `future-call`, `send`, `send-off`, `swap!`, `reset!` and `io/reader`, `writer`, `input-stream`, `output-stream`, `copy`.
     - `Thread/sleep`, `Platform/runLater`, and `KeyCode/CONTROL` in tests.
     - Exemptions, each with a reason in the config:
       - sleep: `common.timing`, `events.core`, `input.gamepad`, `profiling.async-profiler`, tests, and new, `input.djlink`. Its worker polls DeviceFinder every 100 ms while it waits for a player (`await-devices!`), on its own thread; it paces no output, like the gamepad's poll loop.
       - `runLater`: `ui-code` (views, css, subs), `events.core` and tests.
       - `KeyCode/CONTROL`: `ui-test.testfx`.
     - The rekordbox and djlink handlers and effects had no finding.
     - The one `src/` edit: the sleep in `hello.clj`'s `-main` comment example went.
   - **02's groups**, with `[/\\\\]` in every file pattern:
     - `djlink` and `rekordbox` are in `core-code`.
     - `device-io` gains `input.djlink` (the CDJ network owner) and `input.djlink-sim` (its stand-in). `djlink/` holds only `decks.clj`, the pure deck model, which `subs` and `timeline/playback` require; no view requires the owner.
     - 0 violations; no code fix was needed.
   - **`:redefined-var` is an error.** Its three test findings:
     - `shows_test` defined `u3` twice with the same uuid; the second went.
     - `migration_test`'s `selector` is now `old-selector`. kondo 2026.10.26 lists a `clojure.core/selector` that 1.12.4 doesn't have.
     - `load_warning_test` excludes `clojure.core/load`, which also ends the WARNING it printed at load.
   - **04's clean-up:**
     - The five locks bind the slot in a `let`.
     - The unknown-key findings: `history_test` asks `contains?`, and `rig_test` uses `get`, since kondo takes `auto-groups` for its five folded keys only.
     - Dead private vars were deleted only when `git grep` for the name found no other use: no `#'` ref, `resolve`, test or `dev/` hit.
5. **CI:**
   - Lint job: `--fail-level warning`, then the tripwire (it runs even when kondo fails, and annotates the line).
   - `build-and-test`: `clojure -M:linux:reflection` before the unit tests, and an `if: failure()` upload of `test-results/` as `unit-test-results`.
   - The trailer check is its own workflow (a deviation, below).
6. **Q3:** the pinned action (v1.0, `1d75404d`) has `review_rules_file`, "a file containing custom review rules to be added to the AI system prompt". Its `input-processor.js` reads the file through the GitHub API at the PR's head commit, so the job needs no checkout. It now passes `AGENTS.md`.

**The tripwire's id pattern.** A comment line counts as citing one if it contains:
- a `plans/` path;
- a finding id: capital letters and digits, parts joined by `-`, ending in a digit (`MR1`, `D-28`, `RK-14`, `Q-Z1-5`);
- or `#n`.

Today it flags only `events/handlers/files.clj:30`, the dead handler lane A deletes. Expected; the lint job is red on this branch alone.

**The safety paths the trailer check warns on.** Whole files:
- `animation/safety.clj`, `idn/frame_rules.clj`, `events/safety_guard.clj`;
- the tests named for them: `safety_test.clj`, `frame_rules_test.clj` and `ui_test/safety_editor_test.clj`. `safety_guard.clj` has no test file of its own.

Hunks:
- in `multi_engine.clj`, a hunk inside or naming `guard-safety` or `projector-frame`. Hunk headers name the enclosing `(def…` form, through a per-run attributes file passed with `-c`;
- in `streaming_engine.clj`, a hunk changing the `sanitize-frame` call;
- in the tests that hold the other safety checks (`multi_engine_test`, `streaming_engine_test`, `engine_wire_test`, `projector_handlers_test`, `history_handlers_test`, `show_lock_test`), a hunk that mentions safety.

The warning names the files it matched.

## Commits

| Commit | Subject |
|---|---|
| `b1c93c5b` | perf(animation): type-hint the safety zone's rect, no reflection per frame |
| `74899f3d` | perf(output): type-hint the output path's other 16 reflective calls |
| `26abad35` | test(build): a reflection check, none allowed in the output path |
| `a5a8c3a3` | chore(lint): fix kondo's 22 warnings |
| `b20ddeda` | chore(lint): five API bans, four boundaries, :redefined-var an error |
| `4b6b697c` | chore(lint): unused imports and private vars on, and four more linters |
| `0dc97b18` | ci(lint): kondo fails on warnings; excuse comments must cite a plan |
| `36f92267` | ci(build): the reflection check before the unit tests; keep a failing unit run's test-results/ |
| `459f7d57` | ci: commit trailers: an oracle change needs Oracle-change:, a safety change gets a warning |
| `b58ea6c1` | ci(review): the Gemini review reads AGENTS.md (Q3) |
| `f686abd4` | chore(lint): drop css/list.clj's redundant :redefined-var ignore |

`4b6b697c`'s message says "12 imports" at 41a7a5ec. There were 13: 11 removed in that commit plus `StringConverter`, and `dnd_repro`'s 2 earlier in `a5a8c3a3`.

## Tests run (focused only; no full suite, as the brief asks)

- `animation.safety-test` and `backend.multi-engine-test`: 66 tests, 426,321 assertions, 0 failures.
- After the hints: `idn.{hello,fake-dac,fragmentation}-test`, `backend.{idn-stream,engine-wire,streaming-engine}-test`, `output.{driver,addons}-test`: 121 tests, 885 assertions, 0 failures. `integration.idn-hello-test` (loopback): 2 tests, 0 failures.
- After the 22 warnings: the 17 namespaces they touch or cover, 320 tests, 4,960 assertions, 0 failures.
- After the imports and private vars: 14 namespaces, 336 tests, 72,063 assertions, 0 failures. The UI runner lists all 491 UI tests, so every UI test namespace still loads. The reflection check loads every `src/` namespace: 102, unchanged.
- The test runner selects nothing for "reflection", so the check never runs as a test.

**Red first** (each probe added, run, removed):
- **Reflection check:**
  - a reflective call in `idn/stream.clj`: "Reflection in the output path", exit 1;
  - the same in `input/link.clj`, whose count is 1: "has 2 warnings, its baseline 1", exit 1;
  - `(+ a b)` in `common/util.clj`, which opts in to boxed-math warnings: "Boxed math", exit 1;
  - link.clj's count raised to 2: "Lower the baseline: … now has 1, not 2", exit 0;
  - a namespace requiring a missing one: "Didn't load … Could not locate …", exit 1.
- **kondo rules:**
  - each ban and boundary through probe files: 28 errors;
  - each exemption turned back to `:error`: its 12 known calls showed;
  - Windows paths (`src\laser_show\views\…`, `C:\…\subs.clj`, `test\…`): the same errors;
  - a `defn-` defined twice in a test: 1 error;
  - the six newly enabled linters: one warning each from one probe file.
- **Tripwire:** probe lines citing a `plans/` path, `MR1`, `Q-Z1-5`, `D-28`, `RK-14` or `#27` pass; uncited TODO, `;;TODO`, HACK, XXX, workaround and "for now" fail; a docstring TODO is ignored.
- **Trailers**, run on the script as the workflow holds it:
  - commits that should warn do: `fa15044c^..fa15044c` (safety.clj and its test), `df65be49`, `dba29bbb`, `645da700`, `05e76f6a`, `26350ca9`, `1b14cc40`;
  - commits that shouldn't, don't: `b1c93c5b` (it has the trailer), `a083c7a4` (a status line in multi_engine), and this lane's 6 commits in `17e72eab..HEAD`;
  - throwaway commit objects (no ref moved): a fixture without the trailer, exit 1; with it, exit 0; `reference_test.clj` without it, exit 1; a merge is skipped and its parents checked; a zero base checks the head alone; a `%` in a subject is escaped.

## Deviations, and why

- **The trailer check is `.github/workflows/commit-trailers.yml`, not a job in `build-and-test.yml`.** That workflow skips docs-only pushes (`**.md`), and the oracle's README is a `.md`. The trailer workflow also has no concurrency group: each push run checks only its own range, so a cancelled one would leave commits unchecked.
- **The oracle rule follows the brief:** any change to the fixtures or `reference_test.clj` needs the trailer. 07 §5.3 asked only when a commit also touches `src/laser_show/idn/`.
- **No dependency in `:reflection`.** 04's sketch added tools.namespace. Without it, `css.reload` and `dev.reload` can't load, so the check skips them by name, as the app does. They have no warnings today.
- **Two private vars excluded instead of deleted.** `:unused-private-var :exclude` lists them, because tests call them through the var:
  - `effects/apply-effects-one-by-one`: the chain-wise fallback, which `points_test` and `effects_test` compare with the composed pass;
  - `frame-service/matches-preview-zone?`: nothing in `src/` has called it since `a2043c27`; only its own test does.
- **`djlink/` is in `pure-code` too.** `decks.clj` says it is pure, and the rule now holds it to that.
- **`app` has no `runLater` exemption:** it calls none today. 01 listed it.
- **The `on-fx-thread` message cites `events/core.clj`'s `effect-clipboard-read`** instead of 01's `:464`: line numbers drift, and that line has moved.

## What's left

- **The tripwire stays red until lane A's `files.clj` deletion merges.**
- **The ratchet only prints.** Making "Lower the baseline" fail would force the lowering; it's one line in `-main`.
- **The trailer check is warn-only for safety**, and agents write trailers too. It becomes a gate only with PR merges (Q2).
- **04's advisory items are untouched:** boxed math outside the opt-in files (282 warnings), and `:unused-binding`.
- **For the integrator, possible conflicts:**
  - `backend/streaming_engine.clj`'s `claim-run!`, `retire-run!`, `revoke-run!`, `report-error!` and `report-ok!` (`:226-371`) now bind their lock in a `let`; lane D2 works near them (`stop-all!` calls `revoke-run!`).
  - `idn/hello.clj`'s `parse-packet-header` arglist (`:349`) and `wrap-channel-message` (`:326-329`) have type hints, if lane D1 edits them.
