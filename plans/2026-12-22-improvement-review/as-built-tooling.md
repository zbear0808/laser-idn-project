# Tooling lane, wave 1: as built

**Status:** Built (2026-12-23), not merged   **Branch:** `improvement-review/tooling`

Items 0.1, 1.11, 1.12 and 0.3. Every finding still held at the branch's base, `35b3104f`.

## Commits

| Commit | Item | What |
|---|---|---|
| `75a74301` | 0.1 | `scripts/check-trailers`, `scripts/ci-failures` reads both workflows, the integrate skill |
| `ce044053` | 1.11 | Add-on `:name` and `:version`, a unit's status in Check address, long LSPS replies |
| `2666ae1a` | 1.12 | Dev reload in dependency order, with the names that failed |
| `31810ca0` | 0.3 | The jar smoke's flags, the weekly release build |

## Red, then green

| Item | Red | Green |
|---|---|---|
| 0.1 | `check_trailers_test.sh` against the workflow's old inline script: 19 cases failed. `ci_failures_test.sh` against the old `ci-failures`: 13 of 15 | Both pass. On real history, `fe86dfbe` and `36643f7b` still fail the check, `ac477179` (wrapped) and the land `2929d1fc` (merge trailer) no longer warn, and `ci-failures 7edc4a30` is red where it said green |
| 1.11 | 185 tests, 20 failures, 2 errors | `addons`, `lsps`, `hello`, `status.words`, `events.projector-handlers`, `events.core`, `events.connection-handlers`, `views.tabs.projectors` and `subs.projectors` tests pass; UI `rig-strip-test`, 23 tests |
| 1.12 | `dev.reload-test`: 2 failures | Passes, with `registries-handlers-test` and `show-clock-test`. In a one-shot headless JVM a Scale of 0.5 still scales after all 347 namespaces reload; on the old code it stopped |
| 0.3 | `build-test`: no such var | Passes. On macOS arm64 the jar was built and the smoke run with the shipped flags, by the step's own lines: exit 0 |

Also clean: kondo on `src test scripts` and on `dev`, the reflection check, `comments-test`, `or-defaults-test`, `docs-test`, `jar-smoke-test`, actionlint on all three workflows. No full suite, sweep or timing test was run.

## How it behaves

- **Trailers.** A trailer counts in the message's last paragraph when that paragraph starts with one; its reason may wrap. One on a merge counts for the commits that merge brought in. `--message FILE` checks the land's message before the merge exists. An unknown base is an error by hand, and on CI means "check HEAD alone", as before.
- **Safety tests** are matched by name (`safety`, `frame_rules`, `test_pattern`, `_dark_test`) under `test/laser_show/`. That covers the twelve in 06 #4, `test_pattern_pin.edn` and `views/components/safety_editor_test.clj`. No safety test was edited.
- **`ci-failures SHA` and `latest`** summarise the Commit trailers run too, and exit 1 if either is red. A push whose trailers run is missing exits 2. A docs-only push is recognised by `build-and-test.yml`'s own `paths-ignore`, after the 60 s wait for a build run. A run id still reads that run alone.
- **Check address** says the worst thing the unit reports, before a missing output: malfunction, offline, excluded, occupied. The occupied bit is dropped from the result while any On IDN laser of ours streams to the same host and port.

## Deviations

- 1.11 needed three files no lane owns: `status/words.clj` and `docs/OUTPUT_DRIVERS.md`, which 04 Q1 and Q2 name, and `events/handlers/projector.clj`, for Q2's step 4. With them go their tests.
- 04 Q1 asked for a case in `subs.projectors-test`, which is the views lane's. `addons-test` titles the failed row instead, which is the call that threw.
- The rig card shows "Streaming" over the check's line while a laser streams, as before: a malfunction then shows only in its tooltip. `views/` is another lane's.
- `AGENTS.md` still says a docs-only land starts no run. It isn't this lane's; the text is below.

## For the integrator to watch on CI

Nothing here has run on GitHub.

1. **Branch run, `lint`:** the two new steps, `check-trailers sandbox test` and `ci-failures test`, pass on Ubuntu (they ran only on macOS's bash 3.2 and BSD tools here).
2. **Branch run, `build-and-test`:** "Start the JAR" prints `The shipped flags: … -XX:+UseZGC …` and passes on Linux.
3. **`gh workflow run release.yml --ref <branch>`**, before the land if possible: "Start the jar" on Windows, macOS Intel and Linux. Windows is the one to read, for the flags line under Git Bash.
4. **The land:** the Commit trailers run is the first to call the script, and `scripts/ci-failures <land>` shows two runs.
5. **The first Monday after, 11:00 UTC:** a scheduled Release Build on master, with `upload-release-assets` skipped.

## Request: AGENTS.md, § Plans, Branches and Merging, Merging

Replace "`scripts/ci-failures --watch --no-macos <sha>` waits for the run and prints what failed (full logs in `test-results/ci/<run>/`); a docs-only land starts no run, so there's none to check." with:

> `scripts/ci-failures --watch --no-macos <sha>` waits for the push's two runs, Build and Test and Commit trailers, and prints what failed (full logs in `test-results/ci/<run>/`); a docs-only land starts only the second, so check it too.

And after "and runs the gate once on that tree: " add "`scripts/check-trailers origin/master HEAD --message <the merge message>`; ".

## Left

Nothing in these four items.
