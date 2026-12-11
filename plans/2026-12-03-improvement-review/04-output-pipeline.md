# 04 · Output pipeline: improvement review

**Status:** Review (2026-12-03)   **Last verified against:** `426648c2`
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-11-07 review 04 #1–#28; agent practices 04, 07, 09, 16, 20 (`plans/2026-12-01-agent-practices-review/00-overview.md@40257272`); performance-recording §8 F-1 (branch `performance-recording/plan`)

Scope: `idn/`, `output/`, `backend/`, `routing/`, `services/`, `profiling/`, `java/` and the two IDN specs in `docs/`. Paths are under `src/laser_show/` unless they start with `test/`, `docs/` or `plans/`. "Hello §x" is `docs/IDN-Hello-2022-03-27-draft.pdf`, "Stream §x" `docs/ILDA-IDN-Stream-rev002.pdf`, "docs §x" `docs/OUTPUT_DRIVERS.md`.

**How it was checked.** Every finding was read in the code. Those marked **Verified** were also run, as probes P1–P12 (below each finding), in one-shot JVMs on loopback only: `clj -J-Dlaser-show.rig-file=<scratch>/rig.edn -J-Dlaser-show.addons-dir=<scratch>/addons -M:mac-arm:dev <probe>.clj` from `/private/var/folders/19/1y1fw6cs2z3bt3f1rjy5d92m0000gn/T/opencode/review-04/` (`probe_pure.clj`, `probe_2.clj`, `probe_3.clj`; that folder gets wiped, so each probe is described where it is used). Byte counts come from ThreadMXBean with escape analysis off (`-XX:-DoEscapeAnalysis -XX:+UseSerialGC -Xmx1g`, the scorecard's flags), so they don't depend on load. No time or fps is quoted as a measurement: five other reviewers loaded the machine (an Apple M1). The few durations given come from the code's own timeouts. Also run, both green: `clj -M:mac-arm:reflection` (no warning in the output path) and `clj -M:mac-arm:test -n laser-show.backend.output-runtime-walk-test` (default 10 seeds, 0 failures).

## 1. Summary

The 2026-11-07 review's big items are built (the output runtime, the show clock, deadline pacing, scan-rate durations, the sanitizer, the IDN conformance work and the fake-DAC harness): 20 of its 28 findings are fixed, 6 partly and 2 are open, and none regressed. The safety stage's invariants hold, except that a driver's frame cut comes after it and drops its dark hold (P1c). Three more limits leak: the test pattern's 50 % ceiling is applied before a calibration curve that can lift it to full power (P3), a scan rate above the driver's own maximum reaches the engine (P4), and the effects grid can run the Master before a 3× boost (F-1, P2). Three correctness bugs have repros: one projector with a bad config keeps every projector from starting (P10), a DAC that's gone still reads "Streaming · 60 fps" (P9), and IDN discovery can overrun the scan's deadline and lose every unit (P7, P11). All of it can be built and proved headless (unit tests, the fake DAC answering, the recording driver, the output-runtime walk, the allocation scorecard); only how a real DAC answers and what the light does at a blocked area need H1.

## 2. Findings

### 2.1 The 2026-11-07 findings, reconciled

| Old # | What | Now | Evidence at `426648c2` |
|---|---|---|---|
| 1 | Messages over 32 KB threw | fixed | `88cd72e0`; `idn/stream.clj:250`, `:83`, `:209-218`, `:333-345` (but see #1 below: the cut) |
| 2 | 8-bit XY unsigned | fixed | `30eea6a4`; `idn/output_config.clj:99-111` |
| 3 | Sequel fragments carried a chunk header | fixed; `MAX_FRAGMENTS_PER_FRAME` still unused by the split | `b1e9aa6a`; `idn/fragmentation.clj:246-284`; `:122-156` (#17) |
| 4 | 1,400-byte MTU against Stream §6.2 | fixed | fragmentation only with `:fragmentation-enabled?` (`idn/driver.clj:166-181`), which no projector config sets (`output/driver.clj:189-203`) |
| 5 | Wall-clock ms timestamps | fixed | `eba8b2f7`, `d4eca31f`; `idn/driver.clj:108-113` |
| 6 | Close broke the sequence; no RT close | fixed; a dead global counter is left | `026b50d2`; `idn/driver.clj:248-266`; `idn/hello.clj:227`, `:331` (#16) |
| 7 | Duration from fps, scan rate ignored | fixed | `2a7e4066`; `idn/stream.clj:574-582`; `idn/driver.clj:135-148` |
| 8 | No frame rules; NaN killed the frame | fixed | `645da700`; `idn/frame_rules.clj:19-31`, called at `backend/streaming_engine.clj:586` |
| 9 | NUL padding; discovery ignored its timeout | partly: names and sizes fixed (`84582845`, `idn/hello.clj:361-407`); timeout and de-dup open | #8 |
| 10 | Several sessions per multi-service DAC | open by design | `idn/driver.clj:14-17`; needs hardware (§5) |
| 11 | Timing advanced at 30 Hz | fixed | `dd106de0`: one 60 Hz show clock (`services/show_clock.clj:269-330`) |
| 12 | Start, stop and refresh raced | fixed | `5dce1326`, `a8b2fd2a`: one lifecycle thread (`backend/output_runtime.clj:357-408`); the walk (`cf46d9a2`) |
| 13 | Engines in the cljfx context | fixed | registry atom (`backend/output_runtime.clj:74`), pure-data status (`:285-330`), walk invariant 4 |
| 14 | `Thread/sleep` pacing | fixed | `eba8b2f7`; `common/timing.clj:92-115`; thread per projector named (`backend/streaming_engine.clj:647-652`) |
| 15 | Refresh only on enable | fixed | fingerprints (`backend/output_runtime.clj:47-69`, `:181-196`) |
| 16 | Send failures invisible, log flood | partly: throttled (`backend/output_errors.clj:55-69`) and shown (`backend/output_runtime.clj:256-283`); a DAC that's gone still reads as streaming | #7 |
| 17 | DNS lookup per packet | fixed | `0ed784b5`; `idn/driver.clj:189-195` |
| 18 | Two copies per packet; lazy `take` | partly: `subvec`, and the truncation warning fires (`idn/stream.clj:333-345`); the copies stay (`:427-430`, `idn/hello.clj:333-336`) | the encode-garbage brief leaves them out of scope |
| 19 | `write-point!` per-point work, boxing, truncation | open | the encode-garbage brief (boxing); #12 (rounding) |
| 20 | Debug strings built per item | fixed | `7d10d018`; `routing/zone_effects.clj:38-46` |
| 21 | Track tree indexed per item | fixed (zones Z4) | `services/frame_service.clj:480` |
| 22 | Exceptions as per-frame control flow | fixed, except while the clock is stale | `backend/multi_engine.clj:186-211`; `:277-281` (#17) |
| 23 | Repeated state reads, duplicate renders | fixed | `dd106de0`, `378db47`; one render per tick (`services/show_clock.clj:122-151`) |
| 24 | Profiler allocation and coverage | partly: send samples in a ring (`profiling/frame_profiler.clj:16-25`); `take-last` costs only 6,032 B a tick (P8); Effects always 0, two JFR events uncalled | #13 |
| 25 | Dead and duplicated code | partly: the duplicates are gone; Hello's DAC registry etc. are test-only | #16 |
| 26 | Docstrings against behaviour | partly: calibration output exists, README fixed; two bit-depth defaults and an always-true guard left | #15, #17 |
| 27 | Preview joined without blanking | fixed | `services/frame_service.clj:575` |
| 28 | No tests for the above | fixed | fake DAC (`2c23e63`), `engine-wire-test`, `wire-property-test`, `reference-test`, `output-lifecycle-test`, the walk |
| carried | Zone precedence, the frame cache key, the cache test, the `string?` shim | superseded (zones Z4 and the show clock) or fixed | `routing/targets.clj:150`; no cache; `routing/zone_effects.clj` is logging only |

From the 2026-11-07 overview: rows 3, 12 and 13 are done. Row 16 is still partly open: the output side is built (`645da700`), and RGB headroom is reviewer 03's. Row 17 is stale: the allocation scorecard exists (agent practices 16), but the per-projector path isn't on it (#14). The open decision on the sequel chunk header is settled (`b1e9aa6a`). One IDN question is still open: VOID padding and 7-octet samples, or NOP and 8 (`plans/2026-12-02-idn-conformance/00-overview.md@74a2ebef` §9, d1 item 2). It's in §5.

### 2.2 The safety stage, checked

The three invariants of AGENTS.md § "Safety Stage: Ask First", path by path:

| Path | What happens | Holds? |
|---|---|---|
| Every driver gets sanitized frames | `sanitize-frame` before every `:send-frame!` (`backend/streaming_engine.clj:586`); the recovery frame is `[]` (`:617`). IDN, LSPS, add-ons and the recording driver all go through `send-frame!` (`:423-435`) | yes |
| The safety zone is last | `guard-safety` wraps the calibration chain (`backend/multi_engine.clj:242-244`) and the test pattern (`:177-182`). After it come only metadata, the sanitizer (drops points, adds dark ones) and the encoders' clamps, which stay inside −1..1 (`idn/output_config.clj:106`) | yes, except the drivers' cuts (#1) |
| A failure goes dark: render, compose, fit guard | a throw empties that cue (`services/show_clock.clj:93-100`) or the provider's frame (`backend/multi_engine.clj:287-290`), so the engine sends `[]` | yes |
| A failure goes dark: safety, a stale clock, a send or the encoder | `[]` (`backend/multi_engine.clj:152-154`, `:277-281`); after a driver's send or its encoder throws, `:on-error`, then `[]` (`backend/streaming_engine.clj:600-622`) | yes |
| Effects, the zone stage | a failing effect is skipped, a whole chain that throws leaves the frame as it was, and a zone pattern that throws leaves the frames where they were (`services/frame_service.clj:238-245`, `:322-330`, `:412-424`; `backend/multi_engine.clj:111-119`) | fail-open by design (`645da700` for effects, zones Z5 for patterns); #5 |
| Identify, the test pattern, BLACKOUT | the dark halves and BLACKOUT send `[]` (`backend/multi_engine.clj:206-207`); the pattern goes through the safety stage | yes; its 50 % ceiling doesn't (#2) |

### 2.3 Network errors and the driver contract, checked

**Network errors** (read; the tests named pin them):
- A send that throws (an interface down, no route) shows as that projector's error and clears with its next frame that goes out (`backend/streaming_engine.clj:600-622`, `report-ok!` `:404-415`). The config stays due (`failed-sends-leave-the-config-due-test`, `test/laser_show/backend/engine_wire_test.clj:240`).
- The other projectors go on, one thread each (`slow-projector-does-not-delay-others-test`, `test/laser_show/backend/output_lifecycle_test.clj:510`).
- An IDN host that doesn't resolve shows the `UnknownHostException`, and it is looked up again after each failed frame, on the streaming thread (`idn/driver.clj:238-242`; `status-reports-engines-and-errors-test`, `:352`). Stop doesn't wait for a lookup (`stop-does-not-wait-for-a-host-lookup-test`, `:582`). LSPS looks its host up once, in `:open`, which is retried every second (`output/lsps.clj:129-164`).
- No built-in output binds a fixed port: each session's socket takes an ephemeral one (`idn/hello.clj:64-70`, `output/lsps.clj:143`), so "port in use" can't happen. An interface change routes the next send of the unconnected socket by the new table.
- The one silent failure is a receiver that's gone: #7.

**The driver contract** (docs §1.7). These are pinned by tests:
- C-1's cleaning (`driver-gets-sanitized-frames-test`, `test/laser_show/backend/streaming_engine_test.clj:592`) and C-2 (`driver-error-calls-on-error-then-blanks-test`, `:609`).
- C-3, C-4 and C-8 (walk invariant 3; `close-runs-once-test`, `:753`; `reopen-error-closes-and-reopens-test`, `:820`).
- C-5 (`stuck-driver-shows-not-responding-test`, `stuck-open-shows-not-responding-test`) and C-7 (walk invariant 4; `open-runs-on-the-streaming-thread-test`, `:766`).
- C-9 (`driver-status-is-sanitized-into-the-status-test`, `throwing-status-is-ignored-test`), §1.5 (`driver-result-defaults-test`), §1.6 A–D, §1.8, and §1.12's outcomes (`test/laser_show/events/core_test.clj:933-973`).

Not pinned:
- C-1's doubles (#10) and C-10's "never turns false again" (#9).
- §1.6 E, a `:ready?` that throws a plain error: only its `{:reopen? true}` form is tested (`:826-829`).
- C-6: `output/api.clj` reaches no app state today (`:17-22`), but no kondo group stops `output/` from requiring `state.core` (`.clj-kondo/config.edn:59`).
- `:max-points-per-frame`, which nothing reads (#1). C-11 can't be tested.

### 2.4 Findings

**1. A driver's cut comes after the safety stage and drops its dark hold.**
- **Now:** IDN cuts an over-long frame in `limit-points` (`idn/stream.clj:333-345`, called at `:372` and `:413`). The limit is one message (`:209-218`): 6,524 samples at 16-bit XY and colour with the config, 8,156 at 16-bit XY and 8-bit colour. LSPS cuts at 65,535 (`output/lsps.clj:175`). The docs' example driver cuts too (`docs/OUTPUT_DRIVERS.md:303`). All three cut after the safety stage. `:capabilities :max-points-per-frame` (docs §1.2) is declared (`idn/driver.clj:294`, `output/lsps.clj:254`) and read by nothing.
- **Problem:** with blocked areas, the safety stage holds `edge-dwell` dark samples at both ends of the frame, because "the jumps into and out of the frame count as not allowed" (`animation/safety.clj:234-268`). A cut keeps the start and drops the end. The frame then ends lit, and the DAC's jump back to the first sample isn't held.
- **Verified (P1c):** a 50-point lit line below a blocked area `[−0.5 −0.2 0.5 0.2]`, then a 7,000-point line above it. The safety stage gives 7,056 points, ending dark. The IDN cut leaves 6,526 (a frame without the config), ending lit at (0.85, 0.5). The jump from there to the first sample at (−0.5, −0.5) crosses the blocked area: `safety/intervals` doesn't allow it.
- **Why it matters:** that hold is exactly what `edge-dwell` is for: light bleeds into a blocked area when the beam switches while it moves (H1 step 3, Z1). The fit guard doesn't prevent such frames, since its point floor keeps 60 % (9,000 of 15,000 points, `animation/fit_guard.clj:56-61`).
- **Severity** Med · **Verified** P1c · **Headless** yes · **Prior** new (old #1's fix added the cut).

**2. The test pattern's 50 % ceiling holds before calibration, not at the laser.**
- **Now:** `engine-inputs` clamps the pattern's brightness (`backend/multi_engine.clj:75-80`, `4999a7f2`). Then `test-pattern-frame` runs the pattern's grid through the projector's calibration chain (`:171-182`). RGB Curves maps every lit value through its curve (`animation/effects/calibration.clj:26-45`), so a curve above the diagonal lifts the pattern.
- **Verified (P3):** brightness 0.5 and the curve `[[0 0] [0.5 1.0] [1 1]]` on red, green and blue: the brightest colour sent is 0.998. `test-pattern-is-never-brighter-than-half-test` (`test/laser_show/backend/multi_engine_test.clj:596-621`) has no calibration chain, so it passes.
- **Why it matters:** the 50 % ceiling is one of AGENTS.md's safety limits. Curves that lift the low end are common on diode lasers. Identify's flash takes the same path.
- **Needs the owner's yes:** is the ceiling the pattern's own brightness, as today, or what reaches the laser?
- **Severity** Med · **Verified** P3 · **Headless** yes · **Prior** new (agent practices 20 §5.3 added the engine clamp).

**3. A scan rate above the driver's own maximum reaches the engine.**
- **Now:** the driver's `:capabilities :scan-rate` range (`output/driver.clj:346-355`) is applied only when the setting is edited (`events/handlers/projector.clj:466-500`). The engine clamps to the global 1,000–100,000 only (`backend/streaming_engine.clj:180`, from `backend/multi_engine.clj:322`). So does the routing, which the fit guard and the cue warnings read (`routing/rig.clj:446`).
- **Verified (P4):** a driver with a maximum of 30,000 and a projector at 60,000: the engine and the routing both use 60,000. `driver/clamp-scan-rate` gives 30,000.
- **Ways in:** a rig file, an add-on update that lowers its maximum, or any path but the settings field.
- **Why it matters:** docs §1.2 says the setting is clamped to the range. Today the driver's `:open` gets twice its device's rate in `ctx`, frames are timed at it, and the fit guard lets twice the points through. This is tightening, which AGENTS.md leaves free.
- **Severity** Med · **Verified** P4 · **Headless** yes · **Prior** new.

**4. The effects grid follows its map's order, so the Master isn't always the last dimmer (F-1).**
- **Now:** `get-active-global-effects` joins the active cells in `(vals effect-chains)` order (`services/frame_service.clj:94-101`). That is the order they were inserted, up to 8 cells, and hash order after that. Its neighbour `get-active-zone-effects` sorts by row, then column, "so the order never depends on the grid map's" (`:108-119`). Intensity clamps colours to 0–1 after each effect (`animation/types.clj:127-134`), and a cell's Intensity goes up to 3.0 (`animation/effects/intensity.clj:20-30`). So the Master caps the light only when it runs last.
- **Verified (P2):** a Master at [0 3] at 0.25 and an Intensity at [1 0] at 3.0. With the Master inserted first, red comes out at 0.75; with the boost first, 0.25. Twelve cells come out as `[22 0 1 11 3 20 2 13 12 21 23 10]` (row × 10 + column), not in reading order.
- **Where the fix belongs:** the frame service owns the order. A fixed order (reading order, as for zone patterns) and "the Master's cell last" both go there. It changes the look of grids whose cells aren't in that order today, so it needs a contact sheet. Even last in the grid, the Master runs before compose, the fit guard and calibration, so an RGB curve can still lift what it dimmed (as in #2). A Master that caps what reaches the laser would have to run in `projector-frame`, which is on the safety list: that's the owner's call. Audience brightness caps are deferred (zones D-31), so today this is an operator's expectation, not a safety limit.
- **Collides with** performance-recording PR-P, whose S-3 and P2 assume fader 1 plays "under the live Master", and whose §8 F-1 asks for this fix. Reviewer 03 owns the Intensity range and colour headroom.
- **Severity** Med · **Verified** P2 · **Headless** yes · **Prior** performance-recording §8 F-1; zones probe v24.

**5. Two fail-open paths for the owner to confirm.**
- **Now:** if a calibration chain throws as a whole, `apply-projector-effects` sends the uncalibrated frame (`backend/multi_engine.clj:111-119`). So does a throw in `report-skips!`, which sits in the same `try` (`:115`) and runs while any output error is failing (`:92`). A failing effect is skipped (`animation/effects.clj:441-449`), by `645da700`'s policy, "skip only the failing effect". So a Master whose Intensity throws is skipped, and the grid's light goes out undimmed. The same goes for an RGB curve that tames a too-bright colour.
- **Why it matters:** the safety stage still clips the result (`failing-calibration-is-still-clipped-test`, `test/laser_show/backend/multi_engine_test.clj:541-552`), but brightness isn't something a safety zone holds.
- **Question for the owner:** should dimmers (Intensity, Blackout, RGB Curves) fail dark instead of being skipped, and should a calibration chain that throws as a whole fail dark? `report-skips!` should move out of the `try` either way.
- **Severity** Low-Med · **Read** (the skip is pinned by `failing-calibration-effect-skips-only-itself-test`, `:445-462`) · **Headless** yes · **Prior** 2026-11-07 04 LE3; overview row 16.

**6. One projector whose engine can't be built stops the whole sync.**
- **Now:** `output-runtime/create-engine` catches only an `ex-info` that has `:driver` (`backend/output_runtime.clj:150-165`), and `start-engine!` calls it outside its `try` (`:167-179`). Anything else leaves `sync!`'s `doseq` (`:191-193`), and `run-next!` logs "Output command failed: :sync" (`:210-215`). The projectors after the bad one in that sync never start, and no projector gets a `:failed` message.
- **Verified (P10):** projector A with `:color-bit-depth 12`, and a good projector B. A gives an `AssertionError` from `make-config`'s `:pre` (`idn/output_config.clj:65-67`, through `idn-config`, `output/driver.clj:200-203`). The registry stays empty, and both projectors stay at `{:state :starting}`, "Starting…" on their cards (`views/components/rig_strip.clj:66-84`). B's fake DAC gets nothing.
- **Other ways in:** a `:driver-config` that isn't a map (`merge` in `output/driver.clj:216`). Both come from a hand-edited rig file or a newer build's options. `failed-start-is-closed-and-reported-test` (`test/laser_show/backend/output_lifecycle_test.clj:336-350`) only covers `start!` throwing, which is inside the `try`.
- **Severity** Med · **Verified** P10 · **Headless** yes · **Prior** new.

**7. A DAC that goes away still reads "Streaming · 60 fps".**
- **Now:** the IDN driver sends and never listens (`idn/driver.clj:201-236`). Nothing calls `send-rt-channel-message-with-ack` (`idn/hello.clj:173-190`). A UDP send on an unconnected socket reports nothing when no one receives.
- **Verified (P9):** an IDN engine streaming to a fake DAC. After the fake DAC's socket closed, the engine went on from 25 to 62 frames in 600 ms, its stats still reading 60 fps, with no error reported.
- **Trace:** the card reads `subs/projector-output-status` (`subs.clj:598-602`) over `[:backend :streaming :status]`. Only the `:output/status` event's effect writes that (`events/core.clj:851-856`), dispatched by the output runtime's status thread (`backend/output_runtime.clj:340-352`). A driver's own `:status` already reaches it (`backend/streaming_engine.clj:844-862`, `backend/output_runtime.clj:256-283`).
- **Why it matters:** the operator is told light is going out when it isn't. Hello §6.3 has the fix. An acknowledge request (0x41) gets a 0x47 reply, which carries a result code (0xEC: all sessions are occupied; 0xED: the client group is excluded), input and pipeline error flags (SeqErr, LAErr, OVErr, MCLErr …), the link quality and the DAC's latency. The driver contract already has the outlets: `:status` (docs §1.9) and threads of a driver's own (§1.10). No view or event needs to change.
- **Severity** Med · **Verified** P9 · **Headless** yes (the fake DAC answers with crafted replies) · **Prior** old #16 (its MR5's optional part); H1 step 1.

**8. IDN discovery can overrun the scan's deadline, and then every IDN unit is lost.**
- **Now:** `discover-devices` ignores its `timeout-ms` and waits 1 s after each reply (`idn/hello.clj:630-666`, `:646`). Then each unit's service map is asked for one after another, waiting up to 1 s each (`:785-806`). The scan gives every discoverer the same 3 s, and drops a late one whole (`output/discovery.clj:156-175`).
- **A catch for the fix:** IDN gets those same 3 s as its own scan time (`output/discovery.clj:80`). So simply honouring `timeout-ms` would leave no time for the service maps: the budget has to be split.
- **Also:** IDN scans only the selected broadcast address (`output/discovery.clj:62-67`), not each interface's (`:broadcast-addresses`, `:186`). §1.12 gives the add-ons those addresses so they reach both Ethernet and Wi-Fi.
- **Verified:** in P11, three units answer the scan but not their service maps: the scan returns `{:error "no answer within 3 s"}` after its 3 s. In P6, one unit answers every 600 ms: `discover-devices` with `timeout-ms` 3,000 runs about 4.9 s and lists that unit 7 times. Nothing was sent in either: the requests were redefined.
- **Severity** Med (UX) · **Verified** P6, P7, P11 · **Headless** yes · **Prior** old #9 (its timeout and de-dup parts).

**9. An engine map can be restarted, and then C-10 and C-3 can break.**
- **Now:** the `:cancelled?` that `:open` gets reads the engine's shared `running?` atom (`backend/streaming_engine.clj:702-703`), which `start!` sets true again (`:775`). `start!` refuses only while `running?` is true (`:766-767`), not while the last run's thread is alive, and `close!` drops the thread (`:802`).
- **Problem:** a stopped run's stuck `:open` sees `cancelled?` turn false again, which C-10 forbids. If it then returns, its thread streams alongside the new one (C-3).
- **Why it's latent:** the runtime builds a new engine for every start (`backend/output_runtime.clj:167-169`). Tests and the REPL can still reach it.
- **Severity** Low · **Read** · **Headless** yes · **Prior** new.

**10. C-1 promises doubles, but the sanitizer passes any number.**
- **Now:** `good-value?` accepts any `number?` (`idn/frame_rules.clj:9-10`), and nothing converts.
- **Verified (P12):** `[[0 0 0 0 0] [1 1 1 1 1]]` reaches the driver as Longs.
- **Why it matters:** the built-in encoders call `double` (`output/sample_format.clj:184-188`, `idn/output_config.clj:106`, `:119`), but an add-on written to C-1 may not.
- **Severity** Low · **Verified** P12 · **Headless** yes · **Prior** new.

**11. The output-runtime walk never sends a lit frame.**
- **Now:** the walk's clock publishes `{:playing? true :cues []}` with no `:engine-inputs` (`test/laser_show/backend/output_runtime_walk_test.clj:233-235`). So `projector-frame` returns nil for every projector (`backend/multi_engine.clj:201-202`), and every frame is empty.
- **Why it matters:** under the walk's faults, the fake DAC's `:frame` rules (a dark first sample, at least 2 samples) never see a lit frame. Neither does any check that the frame after an error is `[]`.
- **Severity** Low-Med (a test gap next to the safety stage) · **Read** · **Headless** yes · **Prior** new.

**12. IDN and the point encoder round the same point differently.**
- **Now:** IDN truncates (`(short (* clamped 32767))`, `(int (* clamped 255))`, `idn/output_config.clj:109`, `:121-122`). The point encoder, which LSPS and add-ons use, rounds half away from zero (`output/sample_format.clj:54-70`, docs §2).
- **Verified (P5):** x 0.5 becomes 16,383 on IDN and 16,384 on LSPS; red 0.999 becomes 254 and 255; red 0.5 becomes 127 and 128.
- **Why it matters:** on IDN an 8-bit colour reaches 255 only at exactly 1.0, and every level sits half a step low.
- **What a fix touches:** it changes IDN's wire bytes. `reference-test` pins no sample values, and the round trips allow one step (`test/laser_show/idn/wire_property_test.clj`).
- **Severity** Low · **Verified** P5 · **Headless** yes · **Prior** old #19.

**13. The status bar's "Effects" time is always 0.**
- **Now:** `record-render!` passes `:effects-time-us 0` (`services/show_clock.clj:102-109`). So `frame-stats` (`:156-165`) and the status bar's "Effects" item (`views/status_bar.clj:146-150`) show 0 µs, and "Base" is the whole render. JFR's FrameGeneration event has the same 0.
- **Also:** `IdnStreamingEvent` and `EffectChainEvent` have no callers (`profiling/jfr_profiler.clj:488-537`, `java/laser_show/profiling/`). The "Send" samples mix every projector and every driver in one ring (`profiling/frame_profiler.clj:16-25`, `:55-70`), under an IDN name.
- **Reachable, but it measures only part of the path:** `docs/PROFILING.md` is linked from AGENTS.md, and its commands exist (`dev/user.clj:249-350`). JFR's spike detection sees only the show clock's render (`profiling/jfr_profiler.clj:234-294`). Each engine's compose, calibration and safety stage show up only inside its "Send" time, so the cost #14 measures has no tool of its own.
- **Severity** Low · **Read** · **Headless** yes · **Prior** old #24.

**14. The per-projector frame path isn't on the scorecard, and with blocked areas the safety stage dominates it.**
- **Now:** the scorecard counts `:encode`, the chains and `:tick` (`test/laser_show/perf/scorecard_test.clj:193-197`). `projector-frame` (compose, fit guard, calibration chain, safety stage) runs for each projector, each frame, on its streaming thread.
- **Verified (P8), bytes allocated per call with escape analysis off, 1,000 points:**

  | Projector | Bytes per frame |
  |---|---|
  | No zone, no calibration | 11,944 |
  | A limit the frame is inside | 308,976 |
  | A limit and one blocked area | 2,752,720 |
  | No zone, a corner pin | 1,115,504 |

- **Where it comes from:** inside a limit, the fast path's `every?`, and `in-rect?`'s three-argument `<=`, which boxes its doubles and builds a seq on each call (`animation/safety.clj:94-96`, `:178-179`, `:281-283`). With a blocked area, `clip-frame` and `hold-dark-jumps` (`:191-268`).
- **Why it matters:** at 60 fps, a projector with a blocked area makes about 165 MB/s of garbage with escape analysis off. The figure with it on is *unverified*. Audience-scanning rigs are the ones with blocked areas.
- **Severity** Med (performance with evidence) · **Verified** P8 · **Headless** yes · **Prior** overview row 17.

**15. IDN has two default output configs, and an unknown bit depth asserts.**
- **Now:** `idn-config` gives 16-bit colour to a projector without `:output-config`, but 8-bit colour to one whose `:output-config` has no `:color-bit-depth` (`output/driver.clj:189-203`). New projectors get 8-bit colour and 16-bit XY (`events/handlers/projector.clj:108`). Any depth but 8 or 16 throws an `AssertionError` (`idn/output_config.clj:65-67`), which is what #6's repro hits.
- **What a fix may touch:** changing either default changes saved rigs' wire bytes (tier 2). Turning the assertion into a message doesn't.
- **Severity** Low · **Read** · **Headless** yes · **Prior** old #26.

**16. Dead code in `idn/hello.clj`.**
- **Now:** the DAC registry and its per-DAC counters, `send-to-dac!`, `ping-*`, the `send-rt-*` helpers, `discover-and-register*`, `get-available-dacs`, `-main`, and the global `sequence-counter` default in `wrap-channel-message` are used only by `test/laser_show/idn/hello_test.clj` and `test/integration/idn_hello_test.clj` (`idn/hello.clj:110-126`, `:154-310`, `:338-341`, `:520-624`, `:668-710`, `:808-897`; the default at `:227` and `:331`). That's about 400 lines. `send-scan-request` and `send-service-map-request` (`:128-152`) stay: discovery uses them.
- **Severity** Low · **Read** (grep) · **Headless** yes · **Prior** old #6, #25.

**17. Small leftovers on the hot path.**
- Two global debug counters are bumped on every frame, even with logging off (`idn/driver.clj:198`, `:218`; `backend/multi_engine.clj:55`, `:229`).
- An always-true guard (`idn/driver.clj:228`).
- While any output error is failing, `report-skips!` copies every error once per frame per projector (`backend/multi_engine.clj:92-102`).
- While the clock is stale, every frame throws "Show clock stalled" (`:127-131`, `:277-281`).
- `MAX_FRAGMENTS_PER_FRAME` isn't applied by `split-frame-into-fragments` (`idn/fragmentation.clj:41-43`, `:122-156`). Fragmentation is off by default.
- `events/handlers/output_sync.clj:9-10` says the provider "reads them live"; it reads the tick.
- **Severity** Low · **Read** · **Headless** yes · **Prior** old #3, #22, #26.

**18. The encode-garbage brief's citations drifted.**
- **Now:** `plans/2026-12-02-encode-garbage.md@e842569c` cites `backend/streaming_engine.clj:536` (now `:586`) and `idn/driver.clj:189` (now `:201-236`). Its other citations hold at `426648c2`.
- **Its numbers stand:** P8 counts the sanitizer at 45,952 bytes per call; the brief has 45,946.
- **Fix:** its header needs re-verifying against `426648c2`.
- **Severity** Low (plan hygiene) · **Read** · **Headless** yes · **Prior** —.

## 3. Proposed improvements

Each improvement names its findings, its tests (NEW unless marked), its effort and risk, and its planning tier (`.agents/rules/planning-guide.md` § "How much plan"). Every tier-2 one opens with the owner's question: "Must files, add-ons or bridges made before this change still work?"

### Quick wins

**QW1 · Start each projector on its own** (#6, #15)
- **Steps:**
  1. Write the failing test first.
  2. `start-engine!` puts `create-engine` inside its `try` and records any `Throwable` as the projector's `:failed` message (`backend/output_runtime.clj:150-179`).
  3. `idn-config` checks the bit depths and throws an `ex-info` with `:driver :idn`: "IDN bit depth must be 8 or 16, not 12" (`output/driver.clj:189-203`).
  4. Add a walk step that sets the IDN projector's colour depth to 12 and back. Walk invariant 2 then counts a projector with a `:failed` message as settled (`test/laser_show/backend/output_runtime_walk_test.clj:317-379`, `:470-499`).
- **Tests:** `laser-show.backend.output-lifecycle-test/one-bad-projector-starts-the-others-test` (P10's two projectors: B streams; A says the message); `…/unknown-bit-depth-is-reported-test`; the walk at its default seeds, and `OUTPUT_WALK_SEEDS=200` in the background before merging.
- **Effort** S · **Risk** Low · **Tier** 1: engine start-up, but no contract changes, and the walk gains the fault, as AGENTS.md asks.

**QW2 · Keep the scan rate in the driver's range wherever it's used** (#3)
- **Steps:**
  1. `create-engine-for-projector` clamps with its driver's `:capabilities` (`backend/multi_engine.clj:320-323`). `driver/clamp-scan-rate` reads the same key on a driver map.
  2. `routing-inputs` gains the drivers' descriptors from `[:backend :output :drivers]`, and `routing` clamps each laser's rate (`routing/rig.clj:380-394`, `:446`). Add the new key to `cached-routing`'s key list.
  3. The clamp only reads descriptor data. Move it where `routing/` can require it without loading the drivers (`output/driver.clj` registers them on load).
- **Tests:** `laser-show.backend.multi-engine-test/engine-scan-rate-keeps-to-its-drivers-range-test` and `laser-show.routing.rig-test/routing-scan-rate-keeps-to-the-drivers-range-test` (P4's driver and projector).
- **Effort** S · **Risk** Low (tightening) · **Tier** 1.

**QW3 · The walk streams light and checks it** (#11)
- **Steps:**
  1. The walk's clock publishes a snapshot with `:engine-inputs` for :a, :b and :i, and one cue: a 50-point lit line to All (`test/laser_show/backend/output_runtime_walk_test.clj:223-238`).
  2. A new invariant 7 (the timing test has 6): after a send that threw, that session's next frame is `[]` (C-2), unless the session ended.
  3. `stream-rules` (`:586-592`) now sees lit frames, so the fake DAC's `:frame` rules run under every fault.
- **Tests:** `laser-show.backend.output-runtime-walk-test/output-runtime-walk-test` (existing), then the 200-seed sweep in the background.
- **Effort** S-M · **Risk** Low · **Tier** 0 (tests only).

**QW4 · Make two contract promises true** (#9, #10)
- **Steps:**
  1. `start!` refuses while the last run's thread is alive: keep that thread until it ends.
  2. `:cancelled?` reads the run (`owns?`), not the engine's flag (`backend/streaming_engine.clj:702-703`, `:766-775`, `:800-802`).
  3. `sanitize-frame` turns any number that isn't a Double into a double, in its slow path only (`idn/frame_rules.clj:9-31`).
- **Tests:** `laser-show.backend.streaming-engine-test/cancelled-stays-true-after-a-restart-test`; `…/restart-while-a-stuck-open-lives-is-refused-test`; `laser-show.idn.frame-rules-test/sanitize-gives-doubles-test`. `…/sanitize-examples-test` and `…/sanitize-invariants-test` stay as they are.
- **Effort** S · **Risk** Low · **Tier** 1. Its commit carries `Safety-reviewed:`, since it edits `idn/frame_rules.clj`.

**QW5 · Profiling that tells the truth, and the leftovers** (#13, #16, #17)
- **Profiling:**
  - Drop the status bar's "Effects" item and `:avg-effects-us`, or measure them (`views/status_bar.clj:146-150`, `services/show_clock.clj:102-109`, `:156-165`).
  - Call `IdnStreamingEvent` from the engine, or delete it, and `EffectChainEvent` likewise.
  - Keep the send samples apart for each projector, and call them "send times" in `docs/PROFILING.md`.
- **Dead code:** delete `idn/hello.clj`'s dead code (#16), with `hello-test`'s registry tests and `test/integration/idn_hello_test.clj`.
- **Leftovers:** make #17's counters count only while logging is on; drop the always-true guard; have `report-skips!` look up its own keys without copying the error map; report a stale clock without a throw; apply or delete `MAX_FRAGMENTS_PER_FRAME`; fix the docstring.
- **Tests:** `laser-show.profiling.frame-profiler-test/send-samples-keep-each-projector-apart-test`. `laser-show.ui-test.streaming-status-test/status-bar-labels-are-never-cut-off-test` (existing, `^:os-specific`) still passes.
- **Effort** S · **Risk** Low · **Tier** 0.

### Medium refactors

**MR1 · Cut over-long frames with a dark hold, before the driver** (#1)
- **The owner's question:** add-ons and bridges made before this still work. The cut only removes points over a limit and adds dark ones; `api/cut-frame` is new and optional; `:max-points-per-frame` keeps its meaning and is now honoured.
- **Contract:** a new rule, **NEW** C-12 in docs §1.7. "A frame never has more points than its driver's `:max-points-per-frame`. One cut to fit ends on `edge-dwell` dark copies of its last kept point. A driver that cuts a frame itself cuts it with `api/cut-frame`."
- **Pin first:** `laser-show.backend.idn-stream-test/over-limit-frame-is-cut-test`, P1c's frame cut to 6,524 samples with the config, green on today's code.
- **Examples** (`edge-dwell` 1, a limit of n = 4; d is a dark point, a–e lit ones):

  | Frame | Cut |
  |---|---|
  | `[d a b c e]` | `[d a b b′]`, b′ a dark copy of b |
  | `[d a b D e]` (D dark) | `[d a b D]`: it already ends dark |
  | 4 points or fewer | the same vector (`identical?`) |

  **Invariants:** at most n points; a prefix of the frame plus dark points; never more lit points than before.
- **Steps:**
  1. Add **NEW** `frame-rules/cut-frame [frame n]` (`idn/frame_rules.clj`).
  2. `sanitize-frame` takes the driver's limit, which the engine passes (`backend/streaming_engine.clj:586`).
  3. `limit-points` (`idn/stream.clj:333-345`) and LSPS's cut (`output/lsps.clj:175`) call `cut-frame`.
  4. Re-export it as **NEW** `api/cut-frame` (`output/api.clj`), and use it in the docs' example driver (`docs/OUTPUT_DRIVERS.md:300-308`).
- **Tests:** `laser-show.idn.frame-rules-test/cut-ends-on-a-hold-test` (the table above) and `…/cut-invariants-test`, seeded; `laser-show.backend.idn-stream-test/over-limit-frame-ends-dark-test` (P1c's frame through the fake DAC); `laser-show.backend.streaming-engine-test/driver-max-points-is-honoured-test`; `laser-show.output.lsps-test/frame-is-cut-at-65535-points-test` (existing; its last point becomes the hold: the LSPS pin). `laser-show.idn.wire-property-test` stays green.
- **Effort** M · **Risk** Low-Med · **Tier** 2: safety, IDN and LSPS wire bytes for frames over the limit, and an outside API addition. It's tightening, so it's free under AGENTS.md, with `Safety-reviewed:`.

**MR2 · Hold the test pattern to 50 % at the laser** (#2)
- **Owner's yes first** on what the ceiling means.
- **If it means the laser:** `test-pattern-frame` clamps the calibrated grid's colours to `test-pattern/max-brightness` before the safety outline is joined (`backend/multi_engine.clj:171-182`). The outline is already drawn at the brightness.
- **Tests:** a new case in `laser-show.backend.multi-engine-test/test-pattern-is-never-brighter-than-half-test` with P3's curve (a new case, free); `…/identify-is-never-brighter-than-half-test`.
- **Effort** S · **Risk** Low (the pattern looks dimmer on lasers whose curves lift it, by design) · **Tier** 2 (safety).

**MR3 · The effects grid in reading order, with the Master last** (#4)
- **The owner's question first:** the Master last in the grid (this plan), or a Master that caps what reaches the laser (after calibration, in `projector-frame`: tier 2, on the safety list).
- **Steps:**
  1. Write the failing tests first.
  2. `get-active-global-effects` sorts the cells by row, then column, as `get-active-zone-effects` does (`services/frame_service.clj:115`). It puts the Master's cell last (`vibes/faders.clj:111-118`, `master-at`).
  3. Draw a frame contact sheet before and after (`laser-show.test-support.contact-sheet`, AGENTS.md "Frames").
- **Tests:** `laser-show.services.frame-service-test/grid-chain-runs-in-reading-order-test` (P2's twelve cells) and `…/master-is-the-grids-last-dimmer-test` (P2's two cells, inserted both ways: 0.25 each time).
- **Coordination:** land it before performance-recording PR-P's P1 and P2. This touches only `get-active-global-effects`, not `render-cue` or `render`, which PR-P changes.
- **Effort** S · **Risk** Low-Med (shows whose cells aren't in reading order look different, which the contact sheet shows) · **Tier** 1.

**MR4 · IDN discovery inside the scan's deadline, on every interface** (#8)
- **Steps:**
  1. `discover-devices` stops at an absolute deadline and lists each unit once, by unit id and address.
  2. Ask for a unit's service map as soon as its reply arrives, on the scan's socket, and collect replies until the deadline. A unit whose map never comes is listed with its default service, as one without services is today (`routing/rig.clj:772`).
  3. IDN gets the scan's deadline less a margin.
  4. IDN sends one scan request to each of `:broadcast-addresses` and to the selected address (`output/discovery.clj:62-80`, `idn/hello.clj:630-666`, `:785-806`).
- **Tests:** `laser-show.idn.hello-test/discover-devices-stops-at-its-deadline-test` and `…/discover-devices-lists-a-unit-once-test`, with redefinitions as in `discover-devices-leaves-out-malformed-replies-test` (`test/laser_show/idn/hello_test.clj:181`); `laser-show.output.discovery-test/units-without-service-maps-are-still-found-test` (P11's case); `…/idn-scans-every-interface-test`.
- **Effort** S-M · **Risk** Low (the Hello requests don't change; there are more of them on a machine with several interfaces) · **Tier** 1.

**MR5 · Put the per-projector path on the scorecard, then lean out the safety stage** (#14)
- **Step 1, tier 0:** three scorecard metrics with P8's inputs: `:projector-frame`, `:projector-frame-blocked` and `:projector-frame-pin`, each with a baseline from the scorecard's own counting JVM (`test/laser_show/perf/scorecard_test.clj:193-197`, `test/laser_show/perf/scorecard.edn`).
- **Step 2, tier 2 (the safety path):**
  1. Pin first: the outputs of `apply-safety` for 200 seeded frames and zones (`laser-show.test-support.walk`'s seeds), committed while today's code makes them.
  2. Then use two-argument comparisons in `in-rect?`, and loops over the vector instead of `every?` and seqs in the fast path, `clip-frame` and `hold-dark-jumps` (`animation/safety.clj:94-96`, `:178-179`, `:191-287`).
  3. The outputs stay identical.
- **Tests:** **NEW** namespace `laser-show.animation.safety-golden-test/apply-safety-matches-the-golden-test`; the existing safety tests unchanged; the scorecard's baselines lowered in the same commit.
- **Claims:** bytes only; any µs figure is *unverified*.
- **Effort** M · **Risk** Med (safety code; the golden pin and the existing tests guard it) · **Tier** 0, then 2, with `Safety-reviewed:`.

### Larger efforts

**LE1 · IDN acknowledgements: DAC liveness and status on the card** (#7; and old #10's occupancy)
- **The owner's question:** DACs that never answer still work. Each frame's payload is the same; only the frame that carries the config asks for a reply, and a DAC that never answers shows nothing new.
- **Contract,** in the IDN driver's docs, from Hello §6.3.3: the reply `47 00 00 2A 0C 00 00 00 00 00 00 FF 00 00 2E E0` is an acknowledgement for sequence 42, struct size 12, result 0x00, no flags, link quality 255, latency 12,000 µs.

  | Reply | The projector's status (through `:status`) |
  |---|---|
  | result 0x00, no flags | `:ok`; `:info {:latency-us 12000 :link-quality 255 :rtt-ms …}` |
  | SeqErr (input flags, bits 4–6), LAErr, OVErr | `:warning`, "The DAC lost packets" and the like |
  | result 0xEC | `:error`, "All of the DAC's sessions are in use" |
  | result 0xED | `:error`, "The DAC excludes this client group" |
  | answered before, silent for more than 1 s | `:warning`, "The DAC stopped answering" |
  | never answered | nothing |

- **Pins first:** `laser-show.idn.hello-test/parse-acknowledge-test`, with literal octets from the spec's table, not the encoder's constants. The fake DAC is now the idn-mock-receiver library (`idn-mock.receiver`, pinned in `deps.edn`): its `wire/check` accepts 0x41, and its receiver already acknowledges 0x41 and 0x45 with the spec's reply (Hello §6.3.3), result 0x00, link quality and latency unknown.
- **Steps:**
  1. Add **NEW** `hello/parse-acknowledge`. `wrap-channel-message` takes the command, 0x40 or 0x41 (`idn/hello.clj:312-336`).
  2. The frame that carries the config, about every 200 ms (`should-resend-config?`, `idn/driver.clj:115-129`), goes as 0x41.
  3. `open` (`idn/driver.clj:49-94`) starts a **NEW** reader thread, `idn-ack-<id>`. It ends when `close!` closes the socket, within `CLOSE_MS` (C-4). It writes the session's atom, which a **NEW** `:status` reads (C-9).
  4. The tests that need other replies (0xEC, silence, a given latency) need a **NEW** `:answer` option, `(fn [request] reply)`, on idn-mock-receiver's receive loop (`idn-mock.receiver/start!`; today only `:respond?` turns every reply off): a change to the library, then its pin moved here, with an `Oracle-change:` trailer.
- **Tests:** `laser-show.idn.driver-test/ack-shows-latency-and-quality-test`, `…/dac-that-stops-answering-warns-test`, `…/occupied-dac-is-an-error-test`, `…/never-answering-dac-shows-nothing-test`, `…/ack-thread-ends-on-close-test`; `laser-show.backend.output-lifecycle-test/ack-status-reaches-the-card-test`; a walk fault, "the DAC stops answering", with the invariant that no `idn-ack-*` thread outlives its engine. `engine-wire-test` stays green.
- **Hardware half:** H1 step 1.
- **Effort** L · **Risk** Med: a Wi-Fi link carries five replies a second (Hello §6.3 warns about two-way traffic), and a DAC may mishandle 0x41 (H1) · **Tier** 2 (IDN wire, driver lifecycle).

**LE2 · One rounding for IDN and the point encoder, together with the encode-garbage brief** (#12, #18)
- **The owner's question:** existing DACs still work, but their bytes change by one step.
- **Pin first:** today's IDN bytes for a seeded set of frames.
- **Steps:** `normalized->output-*` take primitives and round half away from zero with `sample-format`'s scale functions (`idn/output_config.clj:99-122`, `idn/stream.clj:289-325`, `output/sample_format.clj:54-91`). That is the encode-garbage brief's change 1 plus rounding.
- **Tests:** `laser-show.idn.output-config-test/*` (their expectations change: the wire pin); `laser-show.idn.wire-property-test/idn-wire-round-trip-test` and `laser-show.idn.reference-test/*` unchanged; the scorecard's `:encode` lowered.
- **Effort** M · **Risk** Low-Med · **Tier** 2.

**Parked · One IDN-RT session per multi-service DAC** (old #10, 2026-11-07 LE2). Hardware first (§5).

**Decision only · The fail-open paths** (#5). They become a tier-2 change (safety) only if the owner wants dimmers or calibration to fail dark. Moving `report-skips!` out of the `try` is tier 0 either way. Reviewer 03 owns the effects' side.

## 4. Suggested order of work and dependencies

1. **QW1** now: it's ready, needs no question, and is a real bug with a repro. Meanwhile, ask the owner MR1's tier-2 question, MR2's question about the ceiling, and MR3's about the Master: one message.
2. **MR1** (safety), then **MR2** (safety, once the owner says yes).
3. **QW2** (tightening), then **MR3**, before performance-recording PR-P's P1 and P2.
4. **QW3**, so the walk proves MR1 and LE1.
5. **MR4**, then **LE1**. Both touch `idn/hello.clj`, so do them in that order. LE1 also builds on QW1's per-projector failures and QW3's lit walk.
6. **MR5** after MR1: one change near the safety stage at a time, each with `Safety-reviewed:`.
7. **LE2** with the encode-garbage brief, once its header is re-verified.
8. **QW4** and **QW5** any time. Their files don't overlap the others', except `idn/frame_rules.clj` with MR1: merge MR1 first.

**Lanes,** if built in parallel:

| Lane | Files it owns |
|---|---|
| QW1 | `backend/output_runtime.clj`, `idn-config` in `output/driver.clj` |
| QW2 | `create-engine-for-projector` in `backend/multi_engine.clj`, `routing/rig.clj` |
| MR1 | `idn/frame_rules.clj`, `limit-points`, LSPS's cut, `output/api.clj`, `backend/streaming_engine.clj:586`, the docs |
| MR2 | `test-pattern-frame` in `backend/multi_engine.clj` (another function than QW2's; merge one after the other) |
| MR3 | `services/frame_service.clj` |
| MR4, then LE1 | `idn/hello.clj`, `output/discovery.clj`; then `idn/driver.clj`, the idn-mock-receiver library and its pin in `deps.edn` |

**Dependencies on the other areas:**
- **Views/UI (01):** QW5 removes a status bar item. LE1 needs no view change: its status arrives on the card's existing line (`views/components/rig_strip.clj:66-84`).
- **Events/state (02):** QW2 adds the drivers' descriptors (`[:backend :output :drivers]`) to `routing-inputs`. QW1's messages go through the existing `:output/status`.
- **Animation/effects (03):** F-1's semantics (the Intensity range, clamping in `update-point-rgb`, RGB headroom in overview row 16); RGB Curves lifting the pattern (#2); dimmers failing dark (#5). MR5 edits `animation/safety.clj`, in 03's folder and on the safety list.
- **Input/triggers (05):** the Master follows fader 1 (`vibes/faders.clj:41-52`, read once a tick at `services/show_clock.clj:283-285`). Nothing else.
- **Testing/build/tooling (06):** the scorecard metrics (MR5); the walk changes (QW1, QW3, LE1) and their 200-seed sweeps; the fake DAC answering (LE1).
- **Performance recording** (unmerged, `performance-recording/plan`): MR3 resolves its §8 F-1 and should land before its PR-P. QW5 edits `record-render!` (`services/show_clock.clj:102-109`), which `render` calls (`:146`), and PR-T, PR-R and PR-P change `render`: whichever merges second resolves the overlap.

**Candidate plans:**

| # | Plan, in one line | Findings | Tier | Effort | Headless | Needs |
|---|---|---|---|---|---|---|
| A | Start each projector on its own: a bad config fails that projector, with a message | 6, 15 | 1 | S | yes | — |
| B | Cut over-long frames with a dark hold, before the driver; honour `:max-points-per-frame` | 1 | 2 | M | yes | the owner's tier-2 answer; `Safety-reviewed:` |
| C | Keep the scan rate in the driver's range in the engine and the routing | 3 | 1 | S | yes | — |
| D | Hold the test pattern to 50 % at the laser, after calibration | 2 | 2 | S | yes | the owner's yes on the limit's meaning |
| E | The effects grid in reading order, with the Master last | 4 | 1 | S | yes (and a contact sheet) | the owner's answer (grid or laser); before PR-P |
| F | The output-runtime walk streams light and checks it | 11 | 0 | S-M | yes | — |
| G | IDN discovery inside the scan's deadline, on every interface | 8 | 1 | S-M | yes | — |
| H | IDN acknowledgements: DAC liveness and status on the card | 7 | 2 | L | yes (the fake DAC answers) | the owner's tier-2 answer; H1 step 1 afterwards |
| I | The per-projector path on the scorecard, then a leaner safety stage | 14 | 0, then 2 | M | yes | a golden pin first; `Safety-reviewed:` |
| J | One rounding for IDN and the point encoder, with the encode-garbage brief | 12, 18 | 2 | M | yes | the owner's yes (wire bytes, one step) |
| K | One run per engine map; doubles in C-1 | 9, 10 | 1 | S | yes | `Safety-reviewed:` (`idn/frame_rules.clj`) |
| L | Profiling that tells the truth; dead Hello code and leftovers | 13, 16, 17 | 0 | S | yes | — |
| M | Decide whether dimmers and calibration fail dark | 5 | 2 if changed | S | yes | the owner's decision; reviewer 03 |

## 5. Needs hardware or a display

None of these is in H1–H12 as written, except where noted:

- **Several services of one DAC.** Each projector opens its own IDN-RT session (`idn/driver.clj:14-17`), and Hello §7.1 says a second client port opens a second session. Does a unit with two or more services take one session per projector, or report itself occupied? The scan's status bits are parsed (`idn/hello.clj:401-405`) but never shown. H1 step 3 uses several lasers, not several services of one unit. Proposed as H1 step 5.
- **The frame-wrap hold on a laser** (after plan B): at 25 and 40 kpps, a frame of over 7,000 points that wraps across a blocked area shows no bleed. Proposed as an addition to H1 step 3, Z1.
- **0x41 and 0x47 on a real DAC** (after plan H): this is H1 step 1's "log the DAC's acknowledge replies", already listed.
- **NOP or VOID padding** at 16-bit XY and 8-bit colour (`plans/2026-12-02-idn-conformance/00-overview.md@74a2ebef` §9): note whether each DAC at hand draws our 8-octet samples, next to H1 step 1's "record the DAC model and firmware".
