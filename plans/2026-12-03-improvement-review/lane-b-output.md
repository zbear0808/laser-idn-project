# Lane B · output: start-up, the lit walk, the scan rate, the scorecard

**Status:** Done (2026-12-03)   **Last verified against:** `426648c2`
**Depends on:** none   **Supersedes:** none   **Related findings:** 04 #3, #6, #11, #14, #15; 04 QW1, QW2, QW3, MR5 step 1; overview items 1.15, 0.4, 1.4, 0.5

## Start here

Lane B of the 2026-12-03 improvement review (`00-overview.md` § 3, § 4; `04-output-pipeline.md`), on branch `improvement-review/b-output` from `47434a57` (`426648c2`'s code plus the review). Four items, in this order:

1. **1.15** · each projector starts on its own (tier 1);
2. **0.4** · the output-runtime walk streams light (tier 0), right after 1.15: both edit the walk;
3. **1.4** · the scan rate stays in the driver's range (tier 1, tightening: `Safety-reviewed:`);
4. **0.5** · the scorecard counts each projector's path (tier 0, baselines only).

All four are built (each item's As built below); none stopped. The integrator's review findings are fixed on `improvement-review/b-fixes` (from `improvement-review/integration` at `99958c56`): 1, 3, 4, 6 and 7, with 2, 5 and 8 noted. The owner's decision 32 (a rate below its driver's minimum stays as stored) is built on `improvement-review/b-decision-32` (from `c17d003b`). Both are in Review fixes, at the end. Next is the integrator's merge of that branch.

Owed by the integrator (none run here: the machine is shared): `OUTPUT_WALK_SEEDS=200 clj -M:mac-arm:test -n laser-show.backend.output-runtime-walk-test` in the background (items 1.15 and 0.4 change the walk, and review fixes 3, 4 and 7); the full unit and UI suites on the merged tree; the `^:timing` walk (`output-runtime-walk-timing-test`) once no lane runs.

Where this lane meets others:
- `test/laser_show/perf/scorecard_test.clj` and `scorecard.edn`, with lane D's `:calibration`: both append to `count-metrics` and `:bytes-per-call`; keep both. The report's `%-10s` column is narrower than the new names (and `calibration`): left for the merge, so the two lanes don't both change that line.
- `test/laser_show/backend/output_runtime_walk_test.clj`, if lane A's effect-key checks reach the walks: this lane changed `walk-driver`, the walk clock, `next-step`, `run-step!`, `unsettled`, `check-on`, `check` and `walk`'s `failure`.
- `routing/rig.clj` with `zones-revisions/zv0`: one commit, `ee548180` (`routing-keys`, `routing-inputs`, the `:scan-rate` line, the ns's requires).
- For lane E, not changed by the items: the projector settings' rate field showed the stored rate (P4's 60,000), while the engine and the routing run at it kept in the driver's range (30,000). Review fix 6 (`f7b02de3`) adds a "runs at" note next to the field.

## Item 1.15 · Each projector starts on its own (04 #6, #15, QW1)

**Repro** (re-checked at HEAD with a one-shot probe): projector A with `:output-config {:color-bit-depth 12 :xy-bit-depth 16}` and a good B, both on a fake DAC, then `output-runtime/submit-sync!`. The registry stays `[]`, the status `{:a {:state :starting} :b {:state :starting}}`, and B's fake DAC gets 0 frames. The log has `AssertionError: Assert failed: (contains? #{16 8} color-bit-depth)` from `make-config`'s `:pre` (`idn/output_config.clj:65-67`), through `idn-config` (`output/driver.clj:189-203`) and `create-engine-for-projector` (`backend/multi_engine.clj:311`). A `:driver-config` that isn't a map (`"port=1"`) gives a `ClassCastException` from `merge` (`output/driver.clj:216`).

**Root cause:** `create-engine` catches only an `ex-info` with `:driver` and rethrows the rest (`backend/output_runtime.clj:150-165`). `start-engine!` calls it outside its `try` (`:167-179`), so the throw leaves `sync!`'s `doseq` (`:191-193`), and `run-next!` only logs "Output command failed: :sync" (`:210-215`). The projectors after the bad one never start, and none gets a `:failed` message.

**Change:**
- `create-engine` records any `Throwable` as that projector's `:failed` message (`output-errors/message`: an ex-info's message as it is, anything else its class and message) and returns nil, so `sync!` goes on. An ex-info with `:driver` is logged as a warning, as today; anything else as an error with its stack. (The review moves the call into `start-engine!`'s `try`, whose catch stops the engine it started; there is none yet here, so the catch belongs in `create-engine`, whose docstring already promises "nil with the reason as its :failed message".)
- `idn-config` checks both bit depths: anything but 8 or 16 throws `(ex-info "IDN bit depth must be 8 or 16, not 12" {:driver :idn})`, so the card says what to fix.

**Rule to keep:** each projector is tried on its own; the registry holds exactly the wanted projectors whose engine could be built; one that can't be built has no engine and reads `{:state :error :error <why>}`. The defaults don't change (8/16 for a missing depth, 16/16 without `:output-config`): 04 #15's two defaults touch saved rigs' wire bytes, tier 2.

**Tests, failing first:**
- `laser-show.backend.output-lifecycle-test/one-bad-projector-starts-the-others-test`: A (depth 12) and C (a recording driver, `:driver-config "port=1"`) come before B in the sync; B streams to the fake DAC, A reads "IDN bit depth must be 8 or 16, not 12", C "java.lang.ClassCastException: …".
- `…/unknown-bit-depth-is-reported-test`: `driver/projector-config` throws that ex-info, with `{:driver :idn}`, for a colour or an XY depth of 12; streaming, the status says it; set back to 8, the projector streams.
- The walk (AGENTS.md § Testing): **NEW** step `:color-depth` toggles `:i`'s colour depth between 8 and 12 (`:projectors/update-settings`, `events/handlers/projector.clj:475-508`). It takes 4 of the 12 `:wait` percents (`test/laser_show/backend/output_runtime_walk_test.clj:317-339`) and draws nothing more from the seed, so every other step of a seed stays as it was. Settling (`:390-406`) and invariant 2 (`:470-499`) count a wanted projector whose config can't be built as settled once it reads `{:state :error :error <its message>}`, and require it to have no engine. Default seeds only.

### As built
- `d358dc0d` fix: `create-engine` catches any `Throwable` (`backend/output_runtime.clj:150-168`); `idn-bit-depth` in `idn-config` (`output/driver.clj:189-212`); the docstrings of `projector-config`, `status` and `create-engine-for-projector` say what throws. `start-engine!` is unchanged (see Change).
- `7b040478` the walk: step `:color-depth`, `b-cant-build`, settling and invariant 2 as above.
- Before the fix: `one-bad-projector-starts-the-others-test` failed 7 assertions (registry `#{}`, A and C `{:state :starting}`, nothing at the fake DAC), `unknown-bit-depth-is-reported-test` errored (the `AssertionError`). After: both pass, and `-n laser-show.backend.output-lifecycle-test -n laser-show.output.driver-test` ran 55 tests, 452 assertions, 0 failures.
- The walk, default seeds 1–10: 0 failures (42 s; the bad depth was refused 13 times). With the new walk on the old `src/` (stashed), seeds 7, 8 and 9 fail: "the runtime did not settle within 10000 ms: not streaming: {:i {:state :starting}}".
- kondo clean on the changed files; `clj -M:mac-arm:reflection` passed (baseline unchanged).

## Item 0.4 · The output-runtime walk streams light (04 #11, QW3)

**Now:** the walk's clock publishes `{:at-ns … :playing? true :cues []}`, with no `:routing` or `:engine-inputs` (`test/laser_show/backend/output_runtime_walk_test.clj:223-238`), so `projector-frame` returns nil for every projector (`backend/multi_engine.clj:201-202`) and every frame is `[]`. The fake DAC's frame rules (a dark first sample, 2 samples at least: `test/laser_show/idn/fake_dac.clj:317-343`) never see a lit frame, and nothing checks the frame after a failed send (C-2; the engine's error path, `backend/streaming_engine.clj:600-622`).

**Change** (tests only):
- Each tick, the walk's clock publishes what the show clock would for one cue: `:cues [{:cell [0 0] :zone-frames {:all line}}]`, `line` 50 lit points across the middle; `:routing` from the tick's app state (`rig/cached-routing`, as `services/show_clock.clj:221-233` does); `:engine-inputs` from the same state (`multi-engine/engine-inputs`, `backend/multi_engine.clj:62-83`), for `:a`, `:b` and `:i`.
- **NEW** invariant 7: in each session of the recording drivers, after a send that threw an error without `:reopen?`, the session's next send is `[]` (C-2), unless the session ended first (a Stop came, and its next call is `:close`). That `[]` counts whether or not it went out: the engine doesn't send a second one (`:615-622`).
- Invariant 2 sees light: while the walk's clock ticks, each streaming projector sends a lit frame within 5 s (`B_LIGHT_MS`; a recording driver's send with a lit point that returned; for `:i`, a frame with a lit sample at a fake DAC). Without it, nothing would show that the walk streams light, and `stream-rules` (`:586-592`) now checks lit frames under every fault.

**Rule to keep:** no invariant gets weaker. If the lit walk finds a real bug, stop and report it here.

**Tests:** `laser-show.backend.output-runtime-walk-test/output-runtime-walk-test`, default seeds (1–10).

### As built
- `ba6ebb44`: `b-lit-tick` (the walk clock's tick: the cue, `rig/cached-routing`, `multi-engine/engine-inputs`); the light in invariant 2 (`b-check-light`, `B_LIGHT_MS` 5 s: a send block or a reopen left by the last step can be taken after the runtime settles); invariant 7 (`b-check-dark-after-error`, over the walk driver's **NEW** `:b-sends` log per session); the walk driver keeps one frame (`:keep 1`): the walk reads only the calls. Also: a failure's problems are worked out before the teardown, since their lazy checks used to read stopped engines in the report ("inv 5: … isn't running").
- The walk, default seeds 1–10: 0 failures (38 s). An instrumented run (not committed) made 13 light checks with the clock ticking, every streaming projector lit at each; in about half of the walks a send threw and its session sent again, `[]` each time.
- Mutations (not committed): a clock publishing `:cues []` fails 7 of the 10 seeds on the light; a blanking frame of two lit points (`backend/streaming_engine.clj:617`) fails 5 on invariant 7. Both reverted.
- No real bug found at the default seeds. Owed: the 200-seed sweep.

## Item 1.4 · The scan rate stays in the driver's range (04 #3, QW2)

**Repro** (re-checked at HEAD with a probe, P4's driver and projector): a driver with `:capabilities {:scan-rate {:min 1000 :max 30000 :default 30000}}` and a projector of it at 60,000. `create-engine-for-projector` gives an engine at 60,000 and `rig/routing` an output at 60,000; `driver/clamp-scan-rate` gives 30,000.

**Root cause:** the driver's range (`output/driver.clj:346-355`) is applied only when the setting is edited (`events/handlers/projector.clj:466-500`). The engine clamps to the core's 1,000–100,000 only (`backend/streaming_engine.clj:180`, from `backend/multi_engine.clj:322`), and so does the routing that the fit guard and the cue warnings read (`routing/rig.clj:446`). Ways in: a rig file, an add-on update that lowers its maximum.

**Change:**
- **NEW** `laser-show.output.scan-rate`, pure (it requires only `idn.stream`): `clamp [descriptor rate]`, moved from `driver/clamp-scan-rate`, which now calls it; `of-projector [descriptor rate]`, rate or `stream/DEFAULT_SCAN_RATE` without a finite one, through `clamp`. A namespace of its own because `routing/` may not load `output.driver`, which registers the drivers (and loads `idn.driver` and `output.lsps`) when it loads.
- `create-engine-for-projector` (`backend/multi_engine.clj:296-323`) gives the engine `(scan-rate/of-projector output-driver (:scan-rate projector))`.
- `routing-inputs` gains `:drivers`, `[:backend :output :drivers]` (`routing/rig.clj:382-394`), and `routing-keys` (`:380`) with it, for `cached-routing`. `routing` gives each laser `(scan-rate/of-projector (get drivers (:driver p :idn)) (:scan-rate p))` (`:446`).

| Driver's range | Rate | Engine, `ctx` and routing |
|---|---|---|
| none, or IDN's 1,000–100,000 | 60,000 | 60,000 |
| 1,000–30,000 | 60,000 | 30,000 |
| 1,000–30,000 | 10 | 1,000 |
| 1,000–30,000 | none | 25,000 |
| 30,000–40,000 | none | 30,000 |

**Rule to keep:** the engine, its `:open`'s `ctx` and the routing (fit guard, cue warnings) use one rate, inside the driver's range and 1,000–100,000. With no descriptors in state (most tests), the routing is as today. Tightening: each commit carries `Safety-reviewed:`.

**Tests:** `laser-show.backend.multi-engine-test/engine-scan-rate-keeps-to-its-drivers-range-test` (P4: the engine, its `:open`'s `ctx` and the routing at 30,000); `laser-show.routing.rig-test/routing-scan-rate-keeps-to-the-drivers-range-test` (P4's projector, one whose driver isn't installed, an IDN one; `cached-routing` follows new descriptors). Unchanged: `…multi-engine-test/engine-uses-the-projector-scan-rate-test`, `…rig-test/outputs-carry-scan-rate-fit-and-region-fits-test`, `laser-show.output.driver-test/clamp-scan-rate-test`.

**Frames:** a contact sheet before (at `47434a57`) and after: P4's laser with `:fit {:min-fps 60 :dim? true :point-floor 1.0}` and a 1,000-point circle, next to an IDN laser at 60,000. Expected: the P4 laser's sent row dims to half after (30,000 pts/s is 30 fps), the IDN laser's doesn't change. `zones-revisions/zv0` also changes `routing/rig.clj`: the change there stays small, in a commit of its own.

### As built
- `ba677b72` refactor: **NEW** `laser-show.output.scan-rate` (`clamp`, `of-projector`); `driver/clamp-scan-rate` calls `scan-rate/clamp`.
- `ee548180` the routing, a commit of its own: `routing-inputs`' `:drivers`, `routing-keys`, `routing`'s `:scan-rate` (`routing/rig.clj:380-397`, `:450`); `routing/` no longer requires `idn.stream`.
- `83471c3c` the engine: `create-engine-for-projector` (`backend/multi_engine.clj:327`).
- Before the fix the engine test failed 4 assertions (60,000 in the engine, its `ctx` and the routing; a budget of 3,000), the routing test 2. After: `-n laser-show.backend.multi-engine-test -n laser-show.routing.rig-test -n laser-show.output.driver-test` 104 tests, 2,775 assertions; `compose-test`, `zone-routing-integration-test`, `frame-service-test`, `show-clock-test`, `migration-test`, `reactions-test`, `legacy-shows-test` 178 tests, 70,986 assertions; the walk and `output-lifecycle-test` 40 tests, 353 assertions. 0 failures in each.
- Contact sheets `debug-output/lane-b-scan-rate-before.png` (`src/` at `47434a57`) and `…-after.png` (at `83471c3c`), copies and the script (`sheet_scan_rate.clj`) in the lane's scratch folder. Before: every row full white, both lasers at 60,000 pts/s, 60 fps. After: Slow 30k's render and sent rows at half brightness (30,000 pts/s, 30 fps, dimmed 50 %); the IDN laser's rows and the Master are unchanged. The render row dims too: the preview cell has the fit guard, from the same routing.
- kondo clean (one old info at `routing/rig.clj:142`); reflection check passed.

## Item 0.5 · The scorecard counts each projector's path (04 #14, MR5 step 1)

**Now:** the scorecard counts `:chain-1fx`, `:chain-4fx`, `:encode` and `:tick` (`test/laser_show/perf/scorecard_test.clj:193-197`), not `projector-frame` (`backend/multi_engine.clj:186-211`), which runs for each projector each frame on its streaming thread: compose, fit guard, calibration chain, safety stage.

**Change** (tier 0: metrics and baselines, no code): three metrics on probe P8's inputs, 1,000 lit points to All through `projector-frame` for one laser:
- `:projector-frame`: no zone, no calibration;
- `:projector-frame-blocked`: a limit and one blocked area the frame crosses;
- `:projector-frame-pin`: no zone, a Corner Pin.

Their baselines go in `test/laser_show/perf/scorecard.edn`, counted by the scorecard's own JVM (escape analysis off). P8 counted 11,944, 2,752,720 and 1,115,504 bytes per call. Each file keeps the three in one block, so lane D's `:calibration` merges beside them.

**Tests:** `laser-show.perf.scorecard-test/allocation-scorecard-test` (`clj -M:mac-arm:test scorecard`), with checks of the inputs: each frame has its 1,000 points' worth, the blocked frame has dark points the plain one hasn't, the pin moves the points, and nothing fails.

### As built
- `23f4da71`: `b-projector-frame` builds the tick as the show clock does (`rig/routing`, `multi-engine/engine-inputs`) from a state of its own, and counts `#'multi-engine/projector-frame`; `b-blocked-zone` (limit `[-0.9 -0.9 0.9 0.9]`, blocked `[[-0.3 -1.0 0.3 -0.5]]`, which the radius-0.8 circle's bottom crosses) and `b-corner-pin` (a keystone). The three sit together at the end of `count-metrics` and of `:bytes-per-call`.
- Bytes per call, escape analysis off, the same to the byte in two runs (macOS arm64, Homebrew 25.0.5): `:projector-frame` 11,946 (P8 11,944), `:projector-frame-blocked` 2,737,346 for 1,007 points out (P8 2,752,720, another zone), `:projector-frame-pin` 1,115,506 (P8 1,115,504). `clj -M:mac-arm:test scorecard`: 25 assertions, 0 failures.
- The old four count slightly over their baselines on this JDK build (chain-1fx 320,386, +0.1 %; tick 10,362,437, +0.1 %), and the same at `47434a57` (chain-1fx 320,386, tick 10,362,197): not this lane's, inside the 15 %, left alone.
- Counted on macOS arm64 only (`scorecard.edn` says so): CI's Linux run is the first on x86-64; the old metrics were the same to the byte there, so these are expected to be too (*unverified*).

## Review fixes (2026-12-03)

The integrator's read-only review of the lane, fixed on `improvement-review/b-fixes` from `improvement-review/integration` at `99958c56`; each finding re-checked at that HEAD, its failing test first.

- **1 · A driver's range never takes a rate out of 1,000–100,000** (`6ca14630`, with `Safety-reviewed:`). `scan-rate/clamp` took `:min` and `:max` as they were, after the core clamp. `:min 120000` gave the routing 120,000 and `:max 500` gave it 500, while `create-driver-engine` clamped the engine to 100,000 or 1,000 (`backend/streaming_engine.clj:180`). A NaN `:max` gave 0. `(long ##Inf)` threw inside `rig/routing`, so `routing-step` (`services/show_clock.clj:221-233`) kept the last routing, or none. Now only finite bounds count, and `stream/clamp-scan-rate` runs last (`output/scan_rate.clj`), so the core's bounds win.
  - Tests: new cases in `laser-show.routing.rig-test/routing-scan-rate-keeps-to-the-drivers-range-test`, and in `laser-show.backend.multi-engine-test/engine-scan-rate-keeps-to-its-drivers-range-test`, where the engine and the routing agree for 120,000–200,000, 100–500, `##Inf` with 1e30, and NaN. Before: 3 failures and 2 errors ("Value out of range for long: Infinity"). After: the multi-engine, rig and driver tests, 104 tests, 2,780 assertions, 0 failures.
  - The P4 contact sheet, drawn again (`debug-output/lane-b-scan-rate-review-fixes.png`), is byte-identical to item 1.4's after-sheet.
- **7 · Settings that aren't a map, and which bit depth** (`32283172`). `projector-config` refuses a `:driver-config` that isn't a map (nil is still none) with an ex-info, `{:driver id}`: "Output driver :acme/nova's settings must be a map, not 5". The bit-depth message names the depth: "IDN colour bit depth must be 8 or 16, not 12", or XY. The docstrings of `projector-config`, `create-engine`, `status` and `create-engine-for-projector` say so.
  - Tests: **NEW** `laser-show.output.driver-test/config-that-cant-be-built-says-why-test`; `…output-lifecycle-test/one-bad-projector-starts-the-others-test`, where C now reads that message, and a fourth projector, D, whose build throws an `IllegalStateException`, keeps `create-engine`'s catch-all pinned; `…/unknown-bit-depth-is-reported-test`; the walk's `b-cant-build`. Before: 5 failures and 1 error. After: the output-lifecycle and driver tests, 56 tests, 465 assertions; the walk, seeds 1–10. 0 failures in each.
- **3 · The walk checks after a colour depth step too** (`fdb5fdeb`): `(#{:wait :color-depth} (:step step))`. Seeds 1–10 draw 16 waits and 6 colour depth steps, all 6 of them waits before item 1.15, so the 22 mid-walk check points are back. The step draws nothing from the seed. Seeds 1–10: 0 failures.
- **4 · The light check counts only light sent after it starts** (`5156a9db`): `since` is the check's start. A mutation, not committed, that darkens the walk's cue while each light check runs passes all 10 seeds with the old 250 ms look-back, and fails 7 of them now. Seeds 1–10: 0 failures.
- **6 · The Scan rate field says what runs** (`f7b02de3`). The field still shows the stored rate, so typing stores what was typed, kept in the range as before. After it, a **NEW** note, `#projector-scan-rate-runs-at`, "runs at 30000", with the driver's range in its tooltip, shows while `scan-rate/of-projector` (what the engine and the routing use) differs from the stored rate, for an installed driver only.
  - Test: **NEW** `laser-show.ui-test.projector-drivers-test/scan-rate-outside-the-drivers-range-says-what-runs-test`, not `^:os-specific`: before the change it timed out waiting for the note. Its namespace: 19 tests, 106 assertions, 0 failures. `laser-show.css.colour-literals-test` passes (a style class, no literal).
- kondo clean on `src` and `test`; `clj -M:mac-arm:reflection` passed; the docs test passed; the commit-trailers script, run locally on `99958c56..f7b02de3`, warns of nothing.

Noted, not changed:
- **5 · The record of item 1.4's trailers.** The `Safety-reviewed:` trailers of `ee548180` and `83471c3c` say the change only lowers the fit guard's budget and gives "longer frame durations, never shorter". From those commits until `abd35ace` that was wrong for a rate below its driver's `:min`: `of-projector` raised it (p3 in `routing-scan-rate-keeps-to-the-drivers-range-test` went from 25,000 to 30,000), which shortened frames and raised the budget, though it let light reach nowhere new. History isn't rewritten. The owner's decision 32, below, makes the trailers describe what the code does from `abd35ace` on.
- **2 · A handler that throws in the walk's and `output-lifecycle-test`'s `dispatch!`** (both through `events/event-handler`) only leaves an error notice since lane A's catch. Lane A's strict mode, which the test runner turns on for every test, rethrows again once it merges; `dispatch!` is unchanged here.
- **8 ·** The scorecard's baselines get re-counted on the merged tree; nothing changed here.

### Decision 32 (2026-12-03)

The owner's answer: **keep low rates**. Only a stored rate above its driver's maximum is lowered; one below its minimum stays as stored, inside the core's 1,000–100,000. Built on `improvement-review/b-decision-32`, from `improvement-review/integration` at `c17d003b`.

- `abd35ace`, with the trailer `Safety-reviewed: the owner's decision 32 (2026-12-03): …`. `scan-rate/clamp`, which `of-projector` goes through for the engine and its `:open`'s `ctx`, the routing (fit guard, cue warnings) and the Scan rate field's "runs at" note, applies only the driver's finite `:max`. Fix 1 holds: a bound counts only if it is finite (`bound`), and none takes a rate out of the core's range.
- **The edit-time clamp is unchanged** (`events/handlers/projector.clj:466-500`, through `driver/clamp-scan-rate`): it keeps the whole range, `:min` too, now as `scan-rate/clamp-to-range`. A probe compared it with master's body on 20 rates (nil, `"fast"`, NaN, ##Inf, 10 to 200,000, fractional ones) and 12 descriptors: the same as master for none, IDN's, LSPS's, 1,000–30,000, 5,000–30,000, a maximum or a minimum alone, and a fractional maximum of 29,999.7, which it truncates again as master did (`c17d003b` rounded it up to 30,000, above it). It differs only where fix 1 made it: a bound outside the core's range stops at its end (master stored 120,000 for a `:min` of 120,000, and 500 for a `:max` of 500), and one that isn't finite is left out (master threw on ##Inf and stored 0 for a NaN `:max`). `…projector-handlers-test/scan-rate-clamps-to-driver-capabilities-test` and `…/scan-rate-is-clamped-test` pass unchanged: a typed 2,000 on a 5,000–30,000 driver still stores 5,000.
- `docs/OUTPUT_DRIVERS.md` §1.2's `:capabilities` row says what `:open`'s `ctx` gets: the stored rate lowered to `:max`, and one stored under `:min` as it is.
- Tests, failing first on `c17d003b`'s `src/`, 7 failures: p3 stays at 25,000, and a stored 20,000 under the fast driver's 30,000 runs at 20,000 (`…rig-test/routing-scan-rate-keeps-to-the-drivers-range-test`); fix 1's cases with the new expectations, 120,000–200,000 now 60,000 as stored, plus 5,000–30,000 stored at 60,000 and at 2,000, and a maximum of 29,999.7, where the engine and the routing agree (`…multi-engine-test/engine-scan-rate-keeps-to-its-drivers-range-test`); the fractional bound in `…driver-test/clamp-scan-rate-test`. After: the multi-engine, rig and driver tests, 105 tests, 2,798 assertions; the two handler tests, 21 assertions. 0 failures in each.
- `…projector-drivers-test/scan-rate-outside-the-drivers-range-says-what-runs-test`, on a 5,000–30,000 driver: the note for a stored 60,000; none for a stored 2,000, which failed first with "runs at 5000"; a typed 3,000 still stores 5,000. Its namespace, headless: 19 tests, 110 assertions, 0 failures.
- The walk, seeds 1–10: 0 failures. P4's contact sheet is byte-identical to item 1.4's, so no other was drawn. kondo clean; the reflection check, the docs test and the colour-literal test passed.

### The second review (2026-12-03)

The read-only review of the review-fix commits, on the same branch. The integrator confirmed decision 32 as built, with the edit-time clamp as it is: master's throw on a non-finite bound doesn't come back.

What relied on raising a low rate, checked against `abd35ace`: the "runs at" note's tooltip no longer takes a lower bound from `clamp`, and its "a rate typed here is kept in the driver's range" holds, typing going through `clamp-to-range`; `default-scan-rate` (`output/driver.clj`) still starts a new projector inside its driver's range, minimum included, through the edit clamp; `of-projector` still runs a projector without a stored rate at the default; the edit path (`events/handlers/projector.clj:466-473`, the field's `:on-commit`) is unchanged; `multi_engine_test.clj`'s and `rig_test.clj`'s cases were updated in `abd35ace`, and `driver_test.clj`'s `clamp-scan-rate-test` and `projector_handlers_test.clj`'s `scan-rate-clamps-to-driver-capabilities-test` are about editing, so they stay. No change needed there.

- **1 · Settings that aren't a map, on the card and in the fields** (`bd96a041`). The settings sub (`subs/projector-driver`) and every card's summary (`rig-cards`, through `driver/summary-parts`) merged a non-map `:driver-config`, so a string threw a ClassCastException, and `update-driver-config` assoc'd into it. **NEW** `driver/stored-config` reads it as `{}` in those three places: the card and the settings show the field defaults, so the card can show fix 7's message, and a field edit, set or unset, writes a fresh map. A projector with no `:driver-config` is as before; `state/rig_file.clj`'s loader is unchanged. Tests: **NEW** `laser-show.subs-test/settings-that-arent-a-map-read-as-none-test` and `laser-show.events.projector-handlers-test/update-driver-config-replaces-settings-that-arent-a-map-test`, which both threw before.
- **2 · A scan-rate range that isn't a map** (`0d0f2b90`). `clamp-to-range` destructured `[:capabilities :scan-rate]` as it was: a list of odd length, `'(1000 30000 5)`, threw in an edit (Clojure 1.12: "Don't know how to create ISeq from: java.lang.Long"); before decision 32 `clamp` did too, inside `rig/routing`. Both read it through **NEW** `range-of`, nil unless it is a map. Tests: the list in the routing, engine and `clamp-scan-rate-test` cases; the last threw before.
- **3 · What the docstrings and docs §1.2 say** (`f795fa24`): an edit clamps into the driver's `:min`–`:max`; a stored rate only comes down to a finite `:max`, and one under `:min` runs as it is; the core's 1,000–100,000 wins last. `clamp-scan-rate`, `scan-rate/clamp` and `clamp-to-range`, and `docs/OUTPUT_DRIVERS.md`'s `:capabilities` row.
- **4 · The walk's comments say why** (`436321c8`): ";; :color-depth's draws come out of :wait's share, so it keeps their check points", and `next-step`'s "It draws nothing more from the seed: a seed's other steps don't depend on it".
- After all four: the multi-engine, rig, driver, subs, projector-handler and docs tests, 296 tests, 5,074 assertions; `laser-show.ui-test.projector-drivers-test`, headless, 19 tests, 110 assertions; the walk, seeds 1–10. 0 failures in each. kondo clean on `src` and `test`; the reflection check passed; the commit-trailers script on `c17d003b..436321c8` warns of nothing.
