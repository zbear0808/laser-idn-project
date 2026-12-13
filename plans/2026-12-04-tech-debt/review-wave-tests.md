# Review: the wave's tests and test support (plans 09 P1/P2, 11 P1, 13's tests)

Reviewer, read-only. Tree: `tech-debt/integration` at `e84a56bd`, diff `origin/master...e84a56bd` on test/laser_show/test_support/**, ui_test/testfx.clj (+ testfx_test.clj, the P2 controls and tags), services/show_clock_replay_test.clj, views/chrome_reads_test.clj, routing/rig_test.clj, app_logs_test.clj, vibes/faders_test.clj, vibes/reactions_test.clj, 13's one-line test edits, .github/workflows/build-and-test.yml.

**Ran:** `clj -M:mac-arm:test -n` pipeline-test, chrome-reads-test, rig-test, app-logs-test, faders-test, reactions-test, show-clock-replay-test: 99 tests, 3284 assertions, 0 failures. `clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.testfx-test`: 4 tests, 18 assertions, 0 failures. kondo `--lint test --fail-level warning`: 0 errors, 0 warnings. A probe of `events/event-handler` (classpath `-A:mac-arm:test`, `/tmp/nilprobe.clj`) for S1.

No blockers.

## Should-fix

**S1. `pipeline/run-event` doesn't follow up the way the agent does, in two places, and `pipeline-test` pins both.** (`test/laser_show/test_support/pipeline.clj:45-52`, `pipeline_test.clj:26-29`, `:38-39`). The ns docstring says "an event as the event agent runs it".
- *A nil follow-up.* `(remove nil? follow-ups)` skips a nil in `:dispatch-n`, or a `:dispatch nil`. The agent runs it as an event. Probe: a handler returning `{:dispatch-n [nil {...}]}` through `events/event-handler` logged `ERROR laser-show.events.core - Event nil failed; it changed nothing` with an NPE (`handlers/handle-event`'s `(namespace type)`), and `with-handler-errors` writes its failure notice to the status bar. Under strict events it throws. So a handler that emits a nil follow-up passes the helper and breaks in the app. The test asserts the skip (`[{:event/type :timing/c :time 7} nil {:event/type :timing/d}]`).
- *A follow-up's own `:time`.* cljfx's `wrap-co-effects` (`cljfx/event_handler.clj`, 1.10.6) `assoc`s `:time` over every event the agent runs, follow-ups included. Probe: a `:dispatch-n` event carrying `:time 7` reached its handler with the wall clock (`1797121529253`). The helper keeps the 7, and the test pins `[:timing/c 7]`. A top-level event's own `:time` is a fair test affordance, since the private copies P5 replaces pass one. A handler that puts a `:time` on a follow-up is a bug the helper would hide.
- *Fix (before P5 adopts it; nothing calls it yet):* run every follow-up at opts `:time`, overwriting what it carries, as the co-effect does. Make a nil `:dispatch` or a nil `:dispatch-n` entry throw `ex-info` naming the event. Only an unanswered `:show-clock/read` may be nil. Change the two test rows to match, and say in `run-event`'s docstring that only the top-level event's `:time` wins.

**S2. The `:flaky-mac` report step can still fail its job, by hanging.** (`build-and-test.yml`, "Report the :flaky-mac UI tests (non-gating)"). `continue-on-error: true` does cover a red exit, and the step sits after the main run, gated on `!cancelled()`. So a failing test, or the runner's "no tests selected" error, leaves the job green. But the step has no `timeout-minutes`. A hang runs on to the job's `timeout-minutes: 40` after the ~8–10 min whole shard, which cancels macOS shard 1 (red) and skips the "Run add-on loader tests" step after it. The step also runs on `workflow_dispatch`, which is every integrator's `gh workflow run --ref`. macOS doesn't gate a land, so the harm is small. Fix: add `timeout-minutes: 10` to the step (a step timeout with `continue-on-error` keeps the job going).

## Nits

- **N1. `assert-no-node!` now means "absent within 3 s × time-scale", not "absent".** (`testfx.clj:862-864`)
  - *A node that never goes:* still caught. `wait-for!` throws `"Timed out waiting for UI condition"` after 3 s (12 s on macOS). It shows as an ERROR, not a FAIL; the `is` after it is never reached; and the ex-data names the windows and the focus owner but not the selector.
  - *A node that appears late:* not caught, as before. A node that flashes and goes is now missed where an instant check might have landed on it.
  - Of the 15 callers, these mean "never shows": `main_window_test.clj:32`, `:81` (`:81` also checks state through `confirm-open?`), `status_bar_test.clj:20`, `:37`, `djlink_settings_test.clj:55` and `trigger_editor_test.clj:192`. Those are steady-state checks, so nothing regresses. P3 could move them to `ui/holds-for!` over a named window. Adding `:selector` to the throw would make a red run easier to read.
- **N2. One `pipeline-test` check can't fail.** `testing "a registered effect isn't run"` (`pipeline_test.clj:42-43`) can't fail if the effect ran: `:rig/write` to a path that doesn't exist wouldn't throw, and the helper has no dispatch to run it with. It proves that `check-effects!` accepts a registered key. Rename it to say that.
- **N3. The helper's follow-up order isn't always the agent's.** `run-event` follows `:dispatch`, then `:dispatch-n`, then the read. The agent runs `:state` first (`state-first`), then the rest in the effect map's own order. That is a handler's literal order for ≤ 8 keys, and arbitrary beyond. They agree for every handler that lists `:dispatch` before `:dispatch-n`. Worth a line in the docstring.
- **N4. The replay test's clock: sound, with one wall read left.** `a-pass-recording-the-look-leaves-it-on-test` does now run on one clock. Each press's `:input-time` and each tick's `wall-ms` are `wall0` plus the show clock's ms, so `wall-offset` stays `wall0`, and `stamp`/`entry-ms` see agreed times. The pass's stop takes its `:t` from `:input-time` (`handlers/recording.clj:53-57`, `:74-75`). The assertions are unchanged, so it still tests what its `testing` string says. What still reads the wall clock is `effect-show-clock-read`'s `:now-ms` (`events/core.clj:405-410`), which `pad-timing/press-beats` compares with `:input-time`. Here that only feeds the count-in `G`, which is computed only from `:stopped`. The test plays first, so it isn't reached (`recording.clj:459-460`). The other tests in the namespace still tick on the real wall clock, as As built says.
- **N5. The report step's screenshots aren't uploaded when the main run is green.** "Upload UI test results and screenshots" runs on `failure() || cancelled()`, and `continue-on-error` keeps `failure()` false. Its log and its `test-times-flaky-mac.tsv` (uploaded by the `test-times*.tsv` glob) still say pass or fail, which is all the step's note promises.

## Can each new test pass vacuously?

| Test | Fails when |
|---|---|
| `pipeline-test/run-event-runs-follow-ups-…` | `:dispatch-n` isn't followed, or isn't followed depth first. Opts `:time` is ignored. `{}`/nil doesn't return the same state. `event-effects` follows. (Also the S1 rows.) |
| `…/run-event-answers-a-show-clock-read…` | `:clock` isn't called with the request, its answer isn't `assoc`ed as `:clock`, or nil/no clock still follows |
| `…/run-event-refuses-an-unregistered-effect` | `check-effects!` is removed, or not applied to follow-ups |
| `…/undo-depth-and-labels…` | the order is reversed, or the path is wrong. Real handlers (`:cue-chain/set-name`, `:grid/clear-cell`, `:edit/undo`) |
| `testfx-test/holds-for-sees-a-node…` | `holds-for!` doesn't flush/poll (the `< 5000` bound), or returns before `ms` (`<= 100`) |
| `testfx-test/assert-no-node-waits…` | `assert-no-node!` loses its `wait-for!`: the node is there at the call |
| `testfx-test/tooltip-text…`, `start-test-drag…` | the wrong node, no nil for a missing node or tooltip, `open-dragboard!` not redefined (count 0), `:refuse`/`:throw` not wired |
| clipboard and shows-tab controls | the stand-in is skipped (red-checked by the lane) |
| `chrome-reads-test` (2) | a new read in `lint-world` whose value changes on show-clock or output writes (red-checked by the lane). The non-zero `connection`/`low-fps`/`lint` rows prove the counters and the mount are live |
| `rig-test/output-key-covers-drivers-test` | any change to `rig/output-key`'s keys for IDN, other drivers' devices, hand-added or cross-driver ids, or the `pop` → device rule |
| `faders-test/slot-wired-by-every-cue-slot-test` | `slot-wired?` drops any of `library/cue-slots`. It has a negative control (a vibe naming no cue) |
| `reactions-test/reactions-read-every-cue-slot-test` | `reactions` misses a slot, or lists a cell twice. It has a negative control. It also catches a slot added to `cue-slots` that `reactions.clj`, which keeps its own list, doesn't read |
| `app-logs-test` (2) | a catch in `startup-show`, `stop-streaming!`, `release-devices!` or `stop-rig-file!` logs the message without the throwable, or at another level |
| 13's edits (`document_paths`, `history_walk`, `timeline_handlers`, `replay_test`) | dropping the `boolean`/`double` makes each check stricter (a non-boolean or a long would now fail `=`), not weaker |

## Helper names
- No clashes. kondo reports no `:redefined-var` across the merged lanes.
- The new public names (`ui/holds-for!`, `ui/tooltip-text`, `ui/start-test-drag!`, `pipeline/run-event`, `event-effects`, `undo-depth`, `undo-labels`) are always reached through an alias. No test namespace `:refer`s testfx or pipeline.
- The private copies P5 will replace (`tooltip-text` ×5, `undo-depth` ×8, `undo-labels` ×4 …) live in other namespaces, so they don't shadow anything.
- testfx-test's privates (`ms-since`, `after-ms!`, `show-stage!`, `close!`) are local to it.

## Remaining risks
- Nothing adopts `run-event` yet, so S1 bites only when P5 moves the 26 copies onto it. Fix it first, or P5's conversions inherit both gaps.
- The replay test's 50-runs-alone check is still the integrator's (09 As built). The other `show_clock_replay_test` tests still mix the two clocks.

Verdict: land (S1 and S2 are small and could go in before the land, but neither blocks it)
