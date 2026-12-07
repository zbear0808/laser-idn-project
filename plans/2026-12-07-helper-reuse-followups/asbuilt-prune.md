# As built: lane prune (QH4)

Branch `helper-followups/prune`, forked from `helper-followups/integration` at f6bf833e.

## Commits

| Commit | Item | What |
|---|---|---|
| 3e04bcbf | QH4 | refactor: delete the uncalled timing, IDN Hello and OSC fns, in one commit as the owner asked |

## Deleted

- `common/timing.clj`: `nanotime-us`, `nanotime-ms`, `max-busy-wait-nanos` (only `precise-sleep-until` used it), `precise-sleep-until`/`-nanos`/`-us`/`-ms`, `measure-nanos`/`-us`/`-ms`, `fps->interval-us`/`-ms`, `interval-nanos->fps`/`-us->fps`/`-ms->fps`. Their tests in `timing_test.clj` went with them: `nanotime-us-test`, `nanotime-ms-test`, `precise-sleep-until-never-early-test`, `^:timing precise-sleep-until-accuracy-test`, `^:timing precise-sleep-nanos-test`, `precise-sleep-us-test`, `precise-sleep-ms-test`, `measure-{nanos,us,ms}-test`, `fps-interval-us-test`, `fps-interval-ms-test`, `interval-fps-roundtrip-test`, `^:timing precise-timing-loop-test`, `^:performance sleep-comparison-test`. The roundtrip test also called the kept `fps->interval-nanos`, which `fps-interval-nanos-test` still covers, so no kept fn lost coverage. `park-until`'s docstring no longer compares it with `precise-sleep-until`.
- `idn/hello.clj`: `send-rt-channel-message` and `send-rt-channel-message-with-ack`, and `-main`'s third `(comment ...)` block, the only place that called the first. They had no tests. The `CMD_*` constants stay (the spec test `command-words-test` checks them).
- `input/osc.clj`: `format-address-mapping` and `mapping-summary`. They had no tests.

## Docs and config

- `.clj-kondo/config.edn`: dropped `laser-show.common.timing`'s `Thread/sleep` exemption ("a coarse sleep before the busy wait"): with `precise-sleep-until` gone the namespace never sleeps.
- `AGENTS.md` Conventions, kondo bans: "`Thread/sleep` outside the timing primitives (`common.timing`; …)" now reads "`Thread/sleep` (a thread waits with `common.timing`'s `park-until`; …)", since no timing primitive is exempt any more. Its directory-table line ("clock reads and the timing primitives") still holds.
- No doc, script, prompt or add-on fixture named a deleted fn.

## Skipped, and why

- **`send-ping` and `send-rt-close` kept.** The overview's row (from asbuilt-timeline B13) calls all four senders uncalled, but at f6bf833e `ping-device` calls `send-ping` (and `ping-dac!` calls `ping-device`), and `close-dac-connection!` calls `send-rt-close`. The brief says keep any fn something still calls. Those three callers have no caller of their own in `src`, `dev`, `test` or the add-on fixtures (and neither has `abort-dac-connection!` / `send-rt-abort`), but deleting them goes past what the owner answered. See the owner question below.
- `osc/get-mappings` now has no caller (only `mapping-summary` used it). It wasn't on the list, so it stays.

## Tests run (focused)

Deletions only, so no red run.
- `clj -M:mac-arm:test -n laser-show.common.timing-test -n laser-show.idn.hello-test -n laser-show.input.osc-test -n laser-show.idn.reference-test -n laser-show.idn.driver-test -n laser-show.output.discovery-test`: 38 tests, 207 assertions, 0 failures.
- `clj -M:mac-arm:test-integration -n integration.idn-hello-test`: 2 tests, 0 failures.
- `clj -M:mac-arm:test -n laser-show.docs-test -n laser-show.comments-test`: 13 tests, 0 failures (AGENTS.md changed).
- `clj -M:kondo --lint src test --parallel --fail-level warning`: 0 errors, 0 warnings.
- `clj -M:mac-arm:reflection`: passed, every file at its baseline count. The baseline is unchanged.
- `idn.reference-test` and `test-resources/idn-reference/` weren't touched, and no deleted fn was used by them.

## Requests for other lanes

None.

## Questions for the owner

- Delete the uncalled IDN Hello helpers that are left, `ping-device`, `ping-dac!`, `close-dac-connection!`, `abort-dac-connection!`, and with them `send-ping`, `send-rt-close` and `send-rt-abort` (and `-main`'s `ping-device` example)? The driver sends its own close with `create-packet-header CMD_RT_CLOSE` (`idn/driver.clj`), and `hello` is in kondo's `unused-public-var` exclude list. ★ suggestion: yes, as a follow-up commit. `osc/get-mappings` likewise.
