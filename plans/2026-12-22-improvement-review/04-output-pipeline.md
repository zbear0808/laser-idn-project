# 04 Output pipeline: improvement review 2026-12-22

**Status:** Review   **Last verified against:** `853fac6b`

Scope: `src/laser_show/{idn,output,backend,routing,services,profiling}`, `java/`, the IDN specs in `docs/`. Paths below are under `src/laser_show/` unless they start with another folder.

*Ran* means a one-shot headless probe outside the repo (`…/T/opencode/review04/probe.clj` and `probe2.clj`, a temp folder): the real engine over `laser-show.output.recording-driver`'s fake FIFO, the real LSPS driver on loopback, and direct calls. The send counts and queue depths come from the pull loop's own clock on a shared machine. They show behaviour, not speed. Nothing was benchmarked and TLC wasn't run.

## 1. Summary

The IDN path is in good shape: most of the 2026-12-03 findings are fixed, and I found no new fault in the wire format, the safety stage's order or the push loop. The new problems are in the newest code, the pull loop for buffered drivers (`:buffer-state`: LSPS with replies, and the FB3, FB4 and ILDAWave add-ons). There, a picture that takes longer than 50 ms to draw overfills the queue to many times its Lead, then gets dark frames sent into the middle of it (finding 1, High). While nothing is lit, the same loop sends an empty frame about every millisecond (finding 2).

Three findings from the last review are still open and reproduce: IDN discovery loses every unit when a few are slow, a calibration curve lifts the test pattern past 50 %, and a DAC that's gone still reads "Streaming". The rest is small and mostly quick.

## 2. Findings

Counts: 1 High, 8 Med, 6 Low.

### New

**1. High · A picture over 50 ms long overfills a buffered DAC, then gets dark frames in the middle of it.** *Ran.*
- **Checked ([verify-c](verify-c.md)): confirmed, lowered to Med.** Default settings reach it only above 2,083 composed points at 25,000 pts/s. ILDAWave goes black for about 51 ms every 1.4 s; FB3 and FB4 blank between whole frames. The contract does not ask for 200 ms in place of 50: it says "at least every 200 ms". FB3 and FB4 have no flush, so BLACKOUT and E-STOP wait behind the overfilled queue (up to about 150 ms on FB3, *Read*).
- **Where:** `backend/streaming_engine.clj:554` (`keepalive-ns`), `:606` (`due-ns`), `:622-623` (a send when due), `:585-589` (`[]` when the frame is longer than the room).
- **What happens:** `max-gap-ns` gives 50 ms at 60 fps. When 50 ms have passed since the last send, the pull loop sends another whole frame, even with the queue far above its target. A frame of more than `scan-rate / 20` points takes longer than 50 ms to draw, so each keepalive adds more than has played. The queue grows until the frame no longer fits, and from then on the keepalive is `[]`.
- **Measured:** Lead 30 ms, 60 fps, a provider that always returns a lit frame:

  | FIFO | Scan rate | Frame | Queue depth | Sends |
  |---|---|---|---|---|
  | 16,384 | 25,000 | 1,250 | 26–73 ms | 65 lit, 0 dark in 3 s |
  | 16,384 | 25,000 | 1,800 | climbs to about 600 ms in 1.5 s and stays | 53 lit, 9 dark in 3 s |
  | 16,384 | 25,000 | 3,000 | climbs to 510–640 ms | 32 lit, 30 dark in 3 s |
  | 4,096 | 25,000 | 1,800 | 53–148 ms | 45 lit, 17 dark in 3 s |
  | 4,096 | 30,000 | 2,000 | not sampled | 31 lit, 9 dark in 2 s |

- **Why it matters:** `[]` means "dark now, blank as soon as you can" (C-2). LSPS bridges go dark on it. The ILDAWave add-on answers it with CLEAR and forgets its queue (`laser-show-ildawave-addon/src/ildawave/ilw/driver.clj:241-247`). So a heavy picture flickers, and every cue change arrives up to half a second late on a laser set to 30 ms.
- **Refuting it:**
  - The fit guard doesn't prevent it. Its default minimum of 20 fps is exactly the 50 ms line, but its point floor keeps 60 %: 3,000 points at 25,000 pts/s become 1,800 (*Ran*). A lower `:min-fps` (5 is allowed) or a fit guard with reduction off reaches it sooner.
  - `point-budget/fill` never shortens a frame.
  - The contract asks for 200 ms here, not 50: `docs/OUTPUT_DRIVERS.md:147` says "at least every `MAX_GAP_MS` = 200 ms".
  - `pull-keepalive-never-overfills-test` and `pull-driver-keepalive-within-max-gap-test` pin a queue whose reported depth never changes. No test runs a long frame against a FIFO that drains.
- **Limits:** only buffered drivers. Not seen on hardware.
- **Fix:** § 3, M1.

**2. Med · A buffered projector with nothing to draw sends an empty frame about every millisecond.** *Ran.*
- **Where:** `backend/streaming_engine.clj:530-536` (an empty queue always gives a budget and `:wake-at-ns now`), `:622`, `:601`. The only brake is `PULL_MIN_GAP_MS` (`:106`).
- **Measured:** a provider returning nil gave 556 sends of `[]` in 1,000 ms.
- **Why it matters:** `[]` adds nothing to a driver's queue, so the loop asks and sends again at once. This is the state between songs, under BLACKOUT, and on a chase's off steps, for each buffered projector. Each pass runs the frame provider and the driver's send. For LSPS with replies it is up to 1,000 datagrams a second per laser. An add-on that turns `[]` into a run of blanks slows it down (ILDAWave uses the budget), but the contract doesn't ask for that.
- **Fix:** § 3, M1.

**3. Med · One add-on whose `:status` blocks freezes every projector's status.** *Read.*
- **Where:** `backend/output_runtime.clj:285-299`. `publish-status!` polls each driver in turn on the one `output-status` thread, then publishes.
- **Why it matters:** if one `:status` never returns, nothing is published again. Every card keeps its last words: "Streaming" for a laser that has since failed, and no "Safety error" or "not responding" for any laser, because C-5's stuck check runs in the same pass. `docs/OUTPUT_DRIVERS.md:215` says a `:status` must never block, but nothing notices one that does. Other blocking driver calls are contained to their projector.
- **Fix:** § 3, M2. It's in the same function as FV5 and FV6, so do them together.

**4. Med · An add-on whose descriptor has `:version 1.2` breaks Settings → Add-ons.** *Ran* (the throw), *Read* (the callers).
- **Where:** `output/addons.clj:109-129` (`jar-problem` never checks `:name` or `:version`), `:131-134`, `output/driver.clj:292` (`str/blank?` on each).
- **What happens:** `(addon-title {:id :acme/dac :name "Acme" :version 1.2} "acme.jar")` throws `ClassCastException: Double cannot be cast to CharSequence`; a symbol `:name` does the same. The jar itself loads and its drivers register. Then `subs/projectors.clj:236` throws whenever the Add-ons card builds its rows, and `events/handlers/addons.clj:38` throws on Install, so the copied jar gets no notice.
- **Why it matters:** an unquoted version number is an easy mistake, and the pane that should explain it is the one that fails.
- **Fix:** § 3, Q1.

**5. Med · Two projectors can drive one DAC output, and an IDN host can be a broadcast address, with no warning.** *Ran* (no row, the coercion), *Read* (the rest). **Safety: for the owner.**
- **Where:** `routing/rig_check.clj:29-86` has no such row; `rig-check/problems` gives `[]` for two lasers at the same host and service with different zones. `output/driver.clj:265` takes `255.255.255.255` as a host. `idn/hello.clj:57-63` opens a `DatagramSocket`, whose `SO_BROADCAST` is on by default.
- **Why it matters:** each projector clips to its own zone. With two on one output, the scanner draws light that only one of the two zones allows. With a broadcast host, every IDN unit on the network that accepts it draws this projector's picture, whatever its own zone says. Hello § 6.2 allows broadcast streams. Whether a given DAC accepts either is *unverified* (hardware).
- **Fix:** § 3, M3.

**6. Low · "Answers" hides a unit that says it won't take us.** *Read.*
- **Where:** `idn/hello.clj:178-182` parses the scan response's malfunction, offline, excluded and occupied bits. Nothing in `src/` reads them: `check-unit` (`:367-372`) drops them, and `status/words.clj:195-206` says "Answers · <name>".
- **Why it matters:** a DAC held by another controller, or one that excludes our client group, is the case Check address is for. The laser stays dark and the check says it's fine.
- **Fix:** § 3, Q2.

**7. Low · LSPS accepts replies longer than 24 bytes.** *Ran:* a 60-byte datagram starting with a valid reply gave a queue.
- **Where:** `output/lsps.clj:147-156`. The receive buffer is exactly `REPLY_BYTES`, so a longer datagram is cut to 24 and passes the length check at `:137`.
- **Why it matters:** `docs/OUTPUT_DRIVERS.md` § 3.7 says "Exactly 24 bytes; anything else is ignored". Harm is unlikely, since only the bridge's own address counts.
- **Fix:** § 3, Q3.

**8. Low · Small leftovers.** *Read.*
- `backend/multi_engine.clj:240` bumps a counter shared by every engine thread on every frame, even with logging off. The IDN side already moved this inside the check (`8d0197d7`).
- `services/show_clock.clj:74` always gives JFR `:effects-time-us 0`; the field is in `java/laser_show/profiling/FrameGenerationEvent.java` too. Delete it: effects aren't timed apart from the render.
- `idn/stream.clj:268-279` (`limit-points`) cuts with `frame/take`, which can end lit. The engine cuts first (`driver/frame-limit`), so the app never reaches it. `plans/2026-12-04-tech-debt/status-f.md@3feab830` already says to route it through `cut-frame` or delete it.
- `profiling/frame_profiler.clj:59-75` keeps a ring of up to 1,000 samples for every projector and driver ever started, until the app quits.
- Only tests call `compose/cue-points` (`routing/compose.clj:257`), `safety/identity?` and `frame-service/show-grid` (`services/frame_service.clj:95`). `compose/split-sides?` (`:164`) and `compose/cue-plan` (`:189`) have no caller in `src/` either.

### Still open from earlier reviews, checked again

**9. Med · IDN discovery overruns the scan's deadline and loses every IDN unit.** *Ran:* three units that answer the scan but not their service maps gave `{:error "no answer within 3 s"}` after 3,010 ms.
- **Where:** `idn/hello.clj:260` waits 1,000 ms after each reply and never reads `timeout-ms`; `:336-342` asks units for their maps one at a time, 1 s each; `output/discovery.clj:67`; `:149-154` drops a late discoverer whole.
- **Prior:** 04 #8 and `plans/2026-12-04-tech-debt/07-idn-hello.md` P3. The docstring at `idn/hello.clj:246-248` says "within timeout-ms", which isn't true.

**10. Med · The test pattern's 50 % ceiling is applied before calibration.** *Ran:* brightness 0.5 through a curve with `[0.5 1.0]` sends 0.999. **Safety: for the owner.**
- **Where:** `backend/multi_engine.clj:50` clamps; `:183-184` then runs the grid through the calibration chain.
- **Prior:** 04 #2, decision 8. I found no answer to it in `plans/`.

**11. Med · A DAC that's gone still reads "Streaming · 60 fps".** *Read.*
- **Where:** `idn/driver.clj:100-120` sends and never listens; the driver map (`:152-168`) has no `:status`.
- **Since then:** Check address asks once, when the user acts. It doesn't watch a running stream.
- **Prior:** 04 #7, honest-status decision 10 (a later tier-2 plan, which nobody has written).

**12. Low · A calibration chain that throws as a whole sends the uncalibrated frame.** *Read.* **Safety: for the owner.**
- **Where:** `backend/multi_engine.clj:129-135`. The zone still clips it. An unknown effect now goes dark (`55bf9167`), so the two failures disagree.
- **Prior:** 04 #5, decision 16. `verify-safety-stage` lists it under "Left out".

**13. Low · IDN truncates where the point encoder rounds.** *Read.*
- **Where:** `idn/output_config.clj:59-81`: 16-bit XY and both colour depths truncate, 8-bit XY rounds. `output/sample_format.clj:32-46` rounds half away from zero.
- **Prior:** 04 #12, decision 29.

**14. Med · The lifecycle findings FV1 to FV12.** Recorded in `verify-output-lifecycle`; not re-derived here. `output-lifecycle-fixes/plan` has a worktree but no commit yet. Its scope should name finding 3 above.

**15. Low · `streaming_engine.clj` is 874 lines, with the pull loop's decisions inside a closure.** *Read.*
- **Where:** `backend/streaming_engine.clj:548-630`. `send!` (`:568-602`) computes the limit and the room, calls the provider, decides what goes out, sends, and then decides how long to park. `pull-step` is pure and has a table test; the keepalive, the `[]` choice and the overflow wait aren't in it. That's where findings 1 and 2 are.

### Checked, no finding

- **Wire format:** the message and configuration headers, timestamps and wraps, the configuration interval, frame durations and the close pair, against Stream § 2.1, § 2.2, § 6.2 and Hello § 6.2.
- **Bad values:** NaN, infinity and text in a scan rate, lead, bit depth, zone, target steps and driver results. Each is read finite, or fails inside its own projector's catch.
- **Routing:** the fan-out, key order, half regions and Reroute.
- **Allocation:** the scorecard has `:projector-frame` at 8,186 bytes a call, `:projector-frame-blocked` at 52,610 and `:projector-frame-pin` at 52,354 (`test/laser_show/perf/scorecard.edn:154-163`). I propose no new hot-path work: `plans/2026-12-19-tick-cost-review/` lists what is left.

## 3. Proposed improvements

### Quick wins

**Q1 · Check an add-on's `:name` and `:version`** (4). Effort S, risk low.
1. `jar-problem` refuses either one when present and not a string: "Bad laser-show-addon.edn in acme.jar: :version must be text, such as \"1.2\"".
2. Failed rows still pass the raw values to `addon-title`, so `descriptor-keys` keeps only strings.
3. Tests: `addons-test` for the reason, on load and on install; `subs.projectors-test/addon-rows-test` with such a row. Both throw today.
4. Files: `output/addons.clj`, the reasons table in `docs/OUTPUT_DRIVERS.md` § 4.6.

**Q2 · Say when a unit is occupied, excluded or faulty** (6). Effort S, risk low.
1. `check-unit` returns the parsed `:status`.
2. `reach-line` says "Answers, but another controller is using it" (and one line each for the others), tone `:attention`.
3. Tests: `hello-test` with the status octet set, `status.words-test` for each line.
4. Our own stream may be what occupies the unit. Skip the occupied line while this projector streams.

**Q3 · Refuse a long LSPS reply** (7). Effort S, risk low. Receive into `REPLY_BYTES + 1` bytes. Test: a 25-byte reply leaves the queue unknown.

**Q4 · The leftovers** (8). Effort S, risk low. Move the counter inside `idn-stream-logging?`, drop the JFR field, delete `limit-points`' cut, and delete the functions only tests call after `clj -M:callgraph callers` confirms each. `safety/identity?` is in a safety-stage file: leave it out unless the owner agrees.

### Medium refactors

**M1 · Pace the pull loop by its queue** (1, 2, 15). Effort M, risk medium: tier 2, the driver contract (C-14, § 1.6a) and the engine lifecycle.
1. Red tests first, in `streaming-engine-pull-test`, against the draining FIFO:
   - an 1,800-point frame at 25,000 pts/s in 4,096 and 16,384 points: no `[]` before the stop, and the queue never above the target plus one frame;
   - a provider that returns nil: at most one send a tick.
2. Move the decision into a pure step beside `pull-step`. From the buffer state, the frame's length, the last send and now, it returns send, send dark, or wait until.
3. **Keepalive:** a known queue that still holds points is feeding the device, so nothing is due. Count the ask as an attempt, so C-5 doesn't report a stuck driver. Send only below the target, or when a queue hasn't drained for `MAX_GAP_MS`.
4. **Dark:** after an empty frame, wait for the show clock's next tick (`:await`), or one frame interval without a clock. A cue then lights on the tick it starts.
5. Update § 1.6a and C-14. Update the model's `BufferStateReturns` row if the step's outcomes change, then rerun TLC. The integrator runs the 200-seed walk.
6. **Question for the owner:** do any of the DACs need a send more often than their queue does? The add-ons send their own pings, which suggests not.
7. Files: `backend/streaming_engine.clj`, `docs/OUTPUT_DRIVERS.md`, `.agents/skills/verify-output-lifecycle/`, the tests.

**M2 · Keep one slow `:status` from freezing the rest** (3, with FV5 and FV6). Effort M, risk medium: tier 2.
1. Publish on the ticker, from what each engine last reported.
2. Poll drivers on another thread, one at a time per engine. A poll older than `STUCK_MS` marks that projector "The output driver is not responding" and is not started again.
3. Closing waits for, or skips, a poll in progress, which is FV5's fix.
4. Test: a recording driver whose `:status` blocks. A second projector's failed send must still reach the status.
5. Do it inside `output-lifecycle-fixes/plan`, not beside it.

**M3 · Warn about shared outputs and broadcast hosts** (5). Effort S–M, risk low. The warning only informs. Refusing a host is the owner's decision.
1. A `rig-check` row for projectors that are on and share an IDN `[host port service]`: "Left and Right both drive 10.0.0.5 output 1: each zone only limits its own picture." Service 0 means the unit's default service, so it can equal another number; say so rather than guess.
2. ★ Refuse a limited, directed or multicast address as an IDN host when it is typed, and fail the engine with a sentence when a rig file has one. *Otherwise:* warn only.
3. Files: `routing/rig_check.clj`, `events/handlers/projector.clj`, `output/driver.clj`.

**M4 · Discovery inside its deadline** (9). Effort M, risk low: `07-idn-hello.md` P2 and P3 as written.
1. One socket and one absolute deadline. Ask for each unit's map as its scan reply arrives.
2. Keep a unit whose map never comes, with its default service.
3. Tests: the three-unit case above, and a unit that answers every 600 ms.

### Larger efforts

**L1 · Watch the DAC while streaming** (11). Effort L, risk medium: tier 2, needs its own plan and H1 step 1.
1. Send the acknowledge request (0x41) about once a second in place of 0x40.
2. Read replies on a session thread that ends with the socket, and report through `:status`.
3. A DAC that never answered shows nothing new. One that answered and then stopped is a warning.
4. Do it after M2, which makes `:status` safe to rely on.

**L2 · Safety proposals for the owner** (10, 12). Effort S each, plus the full safety gate. Neither is a quick win.
- **Test pattern:** ★ clamp the calibrated grid to `max-brightness` before the outline joins it. This only lowers light. *Otherwise:* keep the ceiling as the pattern's own brightness, and say so in the docs.
- **A calibration chain that throws:** ★ go dark, as an unknown effect does. *Otherwise:* keep sending the uncalibrated picture inside the zone.

**Parked · One rounding for IDN** (13). It moves wire bytes by one step for a gain nobody will see. Do it only when the writers change for another reason.

## 4. Suggested order of work

1. **M1**, after `output-lifecycle-fixes/plan` says which lines it takes: both edit `streaming_engine.clj` and its model. If that plan is weeks off, M1 goes first. It is the only finding here that shows on stage.
2. **Q1, Q2 and Q3** any time, in one small branch.
3. **M2** as part of `output-lifecycle-fixes/plan`.
4. **M4**, then **M3**. Ask the owner about M3's host refusal and L2's two questions in one message.
5. **L1** after M2.
6. **Q4** last. `output-start/q4` changes only the stagger constant in `output_runtime.clj`, its test and one line of the docs, so it conflicts with nothing here.

**Dependencies on other areas:**

| Area | What |
|---|---|
| Views/UI | Q1's row and Q2's line land in existing cards. M3 adds a Check rig row |
| Events/state | M3's host check is in `events/handlers/projector.clj` |
| Animation/effects | L2's calibration question covers dimmers too (decision 16) |
| Input/triggers | none |
| Testing/tooling | M1 adds a draining-FIFO case to the walk's buffered projector |

**Other branches:** `sender-pool/plan` experiments with the same pull loop. Tell it about findings 1 and 2: at a 50 ms frame or longer, and while dark, its send counts and queue depths measure these two bugs.

**Stale plans:**
- `plans/2026-12-21-output-start/` is done and deleted on `output-start/q4`.
- `plans/2026-12-13-real-peers/00-plan.md` F1 is now FV5 and FV6.
- `plans/2026-12-16-walk-races/plan.md` § 2 and `plans/2026-12-21-walk-seed59-hello-0x11.md` describe the same symptom, Hello 0x11 at step 16. Merge them.

## 5. Earlier findings (2026-12-03, area 04)

| # | Finding | Now | Evidence |
|---|---|---|---|
| 1 | A driver's cut drops the dark hold | Fixed | `idn/frame_rules.clj:58-85`, C-12 |
| 2 | Test pattern's 50 % before calibration | Open | Finding 10 |
| 3 | Scan rate above the driver's maximum | Fixed | `output/scan_rate.clj:46-52`, `backend/multi_engine.clj:314`, `routing/rig.clj:455` |
| 4 | Effects grid order, Master last | Fixed as reading order (`563d8d8e`) | `services/frame_service.clj:46-62`. Nothing there puts a Master last |
| 5 | Two fail-open paths | Partly: unknown effects go dark and `report-skips!` is out of the `try`; a throwing chain is still open | Finding 12 |
| 6 | One bad projector stops the sync | Fixed | `backend/output_runtime.clj:118-127`, `one-bad-projector-starts-the-others-test` |
| 7 | A gone DAC reads "Streaming" | Open | Finding 11 |
| 8 | Discovery overruns its deadline | Partly: every interface is scanned and units are listed once (`406cb4b5`); the deadline is open | Finding 9 |
| 9 | A restarted engine breaks C-10 and C-3 | Open, latent: `:cancelled?` still reads the shared flag (`backend/streaming_engine.clj:702`) and `start!` checks only that flag (`:755`). The runtime builds a new engine each time | *Read* |
| 10 | C-1 promises doubles | No longer relevant: C-1 says finite values, and a frame is a packed double array | `docs/OUTPUT_DRIVERS.md` § 1.7 |
| 11 | The walk never sends a lit frame | Not rechecked line by line; `5156a9db` gives the walk a check that light is sent | git log |
| 12 | IDN and the encoder round differently | Open | Finding 13 |
| 13 | "Effects" time is always 0 | Fixed in the status bar and per projector; JFR's field is still 0 | Finding 8, `profiling/latency.clj` |
| 14 | The per-projector path isn't on the scorecard | Fixed | `test/laser_show/perf/scorecard.edn:154-163` |
| 15 | Two default bit depths, an assertion | Fixed | `output/driver.clj:173-189` |
| 16 | Dead code in `hello.clj` | Fixed | 375 lines, was about 900 |
| 17 | Hot-path leftovers | Mostly fixed; one counter is left | Finding 8 |
| 18 | Encode-garbage plan's citations | No longer relevant | The writers were replaced (`75faf30a`, `6e346425`) |

Nothing regressed.
