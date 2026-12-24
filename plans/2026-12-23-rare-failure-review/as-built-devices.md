# As built: the devices lane

**Branch:** `rare-failure-review/devices`, from `81e91e9e`   **Built:** 02 (not F2, F12), 08 (not finding 2), and the add-on test of `00-overview.md` § 3. Every cut was reread at the base first; wave 4 changed none of their reasoning.

## What was done

| Finding | Done | src |
|---|---|---|
| 08 # 1, 02 F1 (D2) | The catch in `worker/stop!` and its sentence, with the four tests (worker and its three helpers, devices, Link, djlink). `join-fully` stays | `common/worker.clj` |
| 02 F1 | Tests only: the gamepad's stop, and djlink's interrupted start. The line that restores the interrupt in djlink's start stays (verify-1) | none |
| 02 F3 | The three stopped-app tests | none |
| 02 F4 | The three tests; a late connect is now just `false` | `input/link.clj` |
| 02 F5 | The four "again" and "after release" blocks | none |
| 02 F6 | The send in flight at the close | none |
| 02 F7, F8, F9 | One test each; the guards of F7 and F8 stay, untested, as § 3 says | none |
| 02 F10 (D6) | The log-once flag and `networks_test.clj`, its only test | `output/networks.clj` |
| 02 F11 | Guard kept. `a-fixed-version-loads-beside-the-broken-one-test` replaces the restart test: it goes red through the same line | none |
| 08 F3 | Both tests and the trace checks, the initial state's "cut short" included | `scripts/tlc.clj` |
| 08 F4, F5, F6 | As reported | `frame_profiler.clj`, `app.clj`, `djlink/decks.clj` |
| 08 F7 | All three | `scripts/tlc.clj` |

**Orphans removed too:** the fake Carabiner's `:hold` (`input/fixtures.clj`, `with-link-beats`), `watching-lookups`' third argument, unused requires and imports, and "a cut-short or malformed trace" in the exit codes of the `create-formal-verification-skill` skill. `jar/build!` gained `:ns-root`, so two jars can share their namespaces.

**Lines** (`git diff --shortstat 81e91e9e`): tests +51 −502; `src/` +10 −33; `scripts/tlc.clj` +9 −32.

## Red runs

- **The add-on test, with the `forget-failed-load!` call taken out:** 2 failures, "Could not load addon-1.1.jar: No such namespace: laser-show-test-addon-36.sample.driver". Green with it back. The lane has no folds, so no other row needed this.
- **`comments-test/short-docstrings`** on `jar/build!`'s docstring, one line too long. Fixed.
- **`app-lifecycle-test/a-midi-system-that-hangs-or-throws-does-not-stop-the-start-test`** (UI, `:278`), red in all four runs on this branch **and in both runs with `src` and `test` put back to the base**. The machine's load was 240 to 350 on 8 cores with the other lanes' JVMs. The FX thread hadn't begun its listing by the time the worker had connected the input; in one run it came second. So this lane didn't cause it. I didn't see it pass here: the integrator should run it on a quiet machine.

## Tests run

- 24 unit namespaces in one JVM: 371 tests, 1 failure (the docstring above). `comments-test` and `addons-test` again after the fix: 40 tests, green. They are worker, devices, link, djlink, djlink-adapter, djlink-sim, gamepad, mapper, recording-driver, addons, discovery, idn driver, frame-profiler, renderer-wiring, decks, djlink-handlers, app-startup, app-logs, comments, docs, or-defaults, show-time, transport-walk, show-clock.
- `renderer-wiring-test` with `:dev:dev-validate`: 4 tests, green.
- `clojure -X:tlc tlc-test/run`: 35 tests, green. TLC itself wasn't run.
- UI: `app-lifecycle-test` and `djlink-settings-test`, 21 tests, green but for the one above.
- kondo on `src test scripts`: clean. Reflection check: passed.

## Left, and for the integrator

- **`no-dark-tail?`'s `(empty? in)`** (`recording_driver.clj`): verify-6 found that no test needs it, before or after 02 F6. Not in the finding, so left.
- **02 F10's commit** has no `Safety-reviewed:` trailer: it touches no safety-stage file. Its body names the commit the flag came from and the owner's yes.
- **Tests that must stay for these cuts:** `core-test/a-retired-instance-does-nothing-test` (02 F3), and `app-lifecycle-test/stop-writes-nothing-and-closes-each-device-once-test` (02 F5).
- **`app-lifecycle-test/stop-on-an-interrupted-thread-still-lets-go-of-the-rig-test`** is still green with `worker/stop!`'s catch gone, so the order the lanes merge in doesn't matter for it.
- **Requests for other lanes:** none.
