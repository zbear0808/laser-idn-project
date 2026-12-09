# As built: lane `evt` (events, state, input, services)

Branch `test-pyramid/evt`, base `test-pyramid-review/review` @ `fc4caa0a`. Plan: `10-build.md` § 4 `evt`.
All local times are on a loaded machine (four other lanes running): `Machine:` lines said "not alone", so they are not timing evidence, only a sign of the waits gone. CI times are Linux, from master's run 48007269405 (`test-results/ci-times/combined-sorted.tsv` in the review worktree).

## Commits

| Commit | What |
|---|---|
| `89f72322` | `discovery/no-answer-text`, pure, with its test; `slow-discoverer-times-out-test` at 200 ms |
| `517d4ba1` | NEW `laser-show.test-support.wait` (`until`, `holds-for`, on `System/nanoTime`) and `wait-test`: **tech-debt/09 P1's wait ns is built** (its § 7 table, § 8's four tests) |
| `c1674750` | rig writer tests on a 100 ms delay with `wait/holds-for`; Exit's rig race on `write-delay-ms` 50; `menu-system-handlers-test`'s private `eventually` is `wait/until` |
| `32abf6f4` | `renders-once-per-tick-test`: 10 ticks a projector count, each waiting until every engine sent |
| `00813df0` | `rekordbox.read-test`: one `:once` OneLibrary stick for the read-only tests |
| `75bd7026` | `menu-file-handlers-test`'s wired re-runs of `{}` go; `corrupt-open` keeps one bad zip; the unused `init-state!` fixtures go |
| `2e1938fe` | NEW `laser-show.state.rig-load/loaded-rig` (pure) and `rig-load-test`; `app/load-rig` is its shell; `rig-report-test`'s read-only banner without the 800 ms window |
| `596bc501` | `learn/takes?` public, NEW pure `learn/fader-step`, NEW `input.learn-test`; `input-test`'s `nothing-sent?` waits go |
| `92614b14` | NEW pure `link/phase-query`, `beat-offset`, `read-phase-answer`; `aligning?` tested; the socket tests that repeated them go |
| `a141346a` | `show-clock/tick!` `[now-ns wall-ms]`: one wall clock a tick (the 1-arity reads it once) |
| `0e00f250` | NEW `menu/new-project [state contents]`; tests of the unreadable default show and the two debug toggles |
| `27151c50` | `beat-offset`'s docstring reworded ("for now" tripped `comments-test`) |
| `c7c38d85` | deslop |

## Red runs (each behaviour change failed first)

- `no-answer-text`: `discovery-test` failed to load, `No such var: discovery/no-answer-text`.
- `loaded-rig`: `rig-load-test` failed to load, no `laser_show/state/rig_load.clj`.
- `takes?`/`fader-step`: `learn-test` failed to load, `takes?` not public. Planted `:press true` in `takes?`: `learn-a-role-ignores-cc-test`, `map-pad-learn-ignores-a-cc-test` and the `learn-test` table failed, so the new "first input taken" checks hold the rule the 150 ms waits held.
- Link: `link-test` failed to load, `No such var: link/phase-query`.
- `tick!`: `a-tick-reads-one-wall-clock-test` failed twice with a 2-arity passing `wall-ms` only to the chase inputs: the engines' `:wall-ms` was this machine's clock, and no `:vibe/advance` came (vibe-step read its own clock).
- `new-project`: `menu-file-handlers-test` failed to load, `No such var: menu/new-project`.
- `wait`: new helper. A planted bug (pred read before the clock in `holds-for`) was **not** caught in 3 runs: the 95 ms row can't see a poll a few µs early. The § 7 rows pass; the invariant "last poll at or after the window" holds by construction (time read before pred).

## Tests run (focused, last run all green)

Unit, one process: `output.discovery-test`, `events.core-test`, `test-support.wait-test`, `state.rig-store-test`, `events.menu-system-handlers-test`, `events.menu-file-handlers-test`, `events.menu-handlers-test`, `events.grid-handlers-test`, `services.show-clock-test`, `rekordbox.read-test`, `state.rig-load-test`, `input.learn-test`, `events.handlers.input-test`, `input.link-test`: 294 tests, 1,935 assertions, 0 failures. `comments-test` green. UI: `ui-test.rig-report-test` 9 tests, 0 failures. kondo `src test scripts` at warning: 0. Reflection check: passed, baseline unchanged.

## Seconds per test (CI Linux before → local after)

| Test | Before | After |
|---|---|---|
| `events.core-test/slow-discoverer-times-out-test` | 3.204 | 0.408 |
| `state.rig-store-test/writer-keeps-only-the-newest-test` | 1.205 | 0.326 |
| `…/flush-writes-the-pending-document-test` | 0.604 | 0.007, plus NEW `flushed-rig-is-not-written-again-when-its-delay-ends-test` 0.209 and `submit-writes-write-delay-ms-after-test` 0.119 |
| `…/flush-waits-for-an-in-flight-write-test` | 0.305 | 0.327 (window kept at 100 ms, now `holds-for`) |
| `events.menu-system-handlers-test/try-again-superseded-by-an-autosave-still-quits-test` | 1.109 | 0.284 |
| `services.show-clock-test/renders-once-per-tick-test` | 0.961 | 0.364 |
| `rekordbox.read-test/usb-formats-test` | 0.134 | 0.001 |
| `…/reads-each-source-kind-test` | 0.259 | 0.219 |
| `…/readers-agree-on-fixture-test` | 0.261 | 0.173 |
| `events.handlers.input-test/learn-cc-needs-movement-test` | 0.305 | 0.014 |
| `…/learn-continuous-ignores-notes-test` | 0.152 | 0.003 |
| `…/learn-a-role-ignores-cc-test` | 0.152 | 0.006 |
| `…/map-pad-learn-ignores-a-cc-test` | 0.151 | 0.001 |
| `input.link-test/a-beat-error-beyond-the-deadband-is-corrected-once-the-short-way-test` | 1.131 | 0.586 |
| `…/no-beat-check-while-the-app-doesnt-align-test` | 0.913 | 0.319 |
| `…/a-beat-error-within-the-deadband-is-left-alone-test` | 0.325 | deleted |
| `…/a-nan-phase-from-carabiner-is-no-correction-test` | 0.325 | deleted |
| `…/the-latency-compensation-runs-the-beats-ahead-test` | 0.063 | deleted here; back since the integrator's `6b3cb5ad` (the only check that `check-beat!` asks `phase-query`'s instant) |
| `events.menu-file-handlers-test/corrupt-open-keeps-current-show-test` | 0.021 | 0.045 (load) |
| `ui-test.rig-report-test/read-only-rig-shows-a-banner-test` | 1.641 (ui-linux) | 4.22: the run's first test (cold toolkit, loaded machine); the 0.8 s sleep and an uncheck are gone |

## Deleted or shrunk assertions: what holds them now

| Gone | Held by | Src change that fails it |
|---|---|---|
| slow-discoverer's "3 s" wording | `discovery-test/no-answer-text-says-whole-seconds-plainly-test` | the whole-seconds branch in `no-answer-text` |
| writer/flush `Thread/sleep 700`, `600` "once" | `holds-for 200` over a 100 ms delay in the same tests; `write-delay-ms` = 500 and the 3-arity's use of it in `submit-writes-write-delay-ms-after-test` | `flush!` leaving the rig pending; the 3-arity not reading `write-delay-ms` |
| menu-file `:944-946`, `:982-984`: `(events/event-handler back)`, `(= replaced (now))`, no file, no exit | the `(= {} (events/handle-event-pipeline …))` beside each: an empty effects map writes, saves and exits nothing | the paste's or Save As result's handler dropping its document-id check, so it returns effects for a replaced document |
| corrupt-open's five content variants, "companions only" | `persistent-test/checked-project-files-test` rows "missing", "nil", "a vector", "cues in a vector"; `serialization-test` rows "a Java object, as it prints", "a second form after it" | a branch of `persistent/checked-project-files`' content check; a lenient `ser/read-edn-member` |
| rig-report read-only: uncheck, sleep 800, file unchanged | `rig-autosave-test/read-only-rig-requests-no-write-test`; `rig-load-test` row "another window holds it" (read-only? true) | dropping `read-only?` from the `:rig/write` request; `loaded-rig` not deriving read-only from `locked?` |
| input-test's 6 `nothing-sent?` | the next "first input taken" check in the same test (one gate, one delivery, `router/dispatch!` synchronous), plus `learn-test`'s tables | `takes?` letting a CC through (planted, caught); `fader-step` capturing under 0.08 |
| link 0.3 row, within-deadband test | `beat-correction-test` rows `:381-386` | `beat-deadband` check in `beat-correction` |
| link NaN test | `read-phase-answer-test` NaN row; `beat-offset-is-…-test` nil row | dropping `cue-timing/finite` in `read-phase-answer`; the `link-phase` guard in `beat-offset` |
| link latency test | `phase-query-runs-the-latency-ahead-test` | dropping `latency-ms` in `phase-query` |
| no-beat-check's two gates (sync off, Align off) | `aligning-needs-all-three-test` | a gate dropped from `aligning?` |

## Deviations

- `holds.clj` not built: per the integrator's correction, the namespace is tech-debt/09 P1's `laser-show.test-support.wait`, with `until` too.
- `tick!`: the plan says "uses its `now-ns`". A wall clock can't come from `nanoTime`, so it's S5's fix: a 2-arity `[now-ns wall-ms]`, with the 1-arity (the clock thread and 148 test calls) reading the wall clock once. `run-clock` keeps the 1-arity: three tests redefine `tick!` as a 1-arity fn.
- `renders-once-per-tick-test`: `with-engines` now passes the engines to `f` (one other caller takes `_`).
- Link's latency row: a `check-beat!` that stopped calling `phase-query` would pass the 0-latency socket tests. Flagged here; the integrator brought the latency test back in `6b3cb5ad`, so that wiring is held again.

## Left

- ~~`persistent/new-project-state` lost its last src caller~~: deleted by the integrator in `6b3cb5ad`, its test callers on `default-show-state`.
- `show-clock-test/engines-read-no-app-state-test` still sleeps 5 ms per tick (not in this lane's list).
- 03 F1 step 2 (scan logic tests into `discovery-test`) waits on tech-debt/04.
