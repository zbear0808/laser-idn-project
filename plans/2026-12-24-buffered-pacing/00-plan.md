# Buffered pacing: a DAC with a queue is fed by its queue

**Status:** Proposed (2026-12-24)   **Last verified against:** `d2946e5c` (host); laser-show-pangolin-addon `fdba087`, laser-show-ildawave-addon `17a076c`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-22-improvement-review/` 04 #1, #2, #15 and M1 (item 2.1), `verify-c.md` § 1

Paths are under `src/laser_show/` unless they start with another folder. "FB:" is `laser-show-pangolin-addon/src/pangolin/flashback/`, "ILW:" is `laser-show-ildawave-addon/src/ildawave/ilw/`. **NEW** marks what doesn't exist yet. The frozen part is [01-contract.md](01-contract.md): the rules, worked numbers and invariants.

**Tier 2:** it changes the driver contract (`docs/OUTPUT_DRIVERS.md` § 1.4, § 1.6a, C-5, C-14), when a send happens, and how soon BLACKOUT reaches the light.

## Start here

Nothing is built. **Next is** the owner's answers below, then P1.

**The fault.** Some DACs play from a queue: FB3, FB4, ILDAWave (ILW), and an LSPS bridge with "Read bridge replies" on. The app tops the queue up to the Lead (30 ms). But 50 ms after any send it sends again, however full the queue is. A picture that takes longer than 50 ms to draw then piles up, stops fitting, and is replaced by "go dark". While nothing is lit, the same loop sends about 1,000 empty frames a second.

**The fix.** The queue alone decides when to send. An empty frame goes out at most once a tick of the show clock. BLACKOUT, E-STOP and Stop are told to the DAC at the next tick or sooner, whatever is queued.

**The host change can't land alone.** Today's 50 ms resend hides four faults that this plan found by modelling each driver (§ 2). With only the host changed, a 3,000-point picture leaves an FB4 dark for 3.0 s of 4.4 s. So the add-ons' fixes land first. They do no harm under today's app.

| Phase | What the user gets | Where |
|---|---|---|
| P1a | Nothing visible yet, but one: a picture near FB3's limit (over about 3,690 points) stops going dark for good | the Pangolin add-on |
| P1b | Nothing visible yet | the ILDAWave add-on |
| P2 | Heavy pictures draw steadily; no flood while dark; ILW and bridges go dark sooner on BLACKOUT | this repo |

### Questions for the owner

- **BP1 (the review's D13) · Which of these do you use as a main output: FB3, FB4, ILDAWave, or an LSPS bridge with "Read bridge replies" on?** Plain IDN isn't affected. A heavy picture on one of these flickers today: over about 2,080 points at 25,000 points a second, so several layered cues or a dense ILDA file. Sets when this is built.
  - ★ A: none yet. It keeps its place in Phase 2. Costs nothing now, and I don't know of a show that hits it.
  - B: one of them; say which. It's built next, and that DAC's check on hardware (H32, § 8) comes before a show.
- **BP2 · FB3 and FB4 can't be told to drop what is queued. Is this wait after BLACKOUT or E-STOP acceptable?** They finish drawing their queue first: in the model about 47 ms at worst for a normal picture, and 99 ms for a heavy one of 1,853 points (136 ms on FB3 and 118 ms on FB4 today). At 3,000 points it stays about 144 ms (141 today on FB3, 136 on FB4). Blocks nothing here.
  - ★ A: accept it. The worst case becomes "the Lead plus one picture", and is written down. Costs up to about 0.15 s of light after the press, with a very heavy picture.
  - B: also send heavy pictures to them in pieces, so light is out within about the Lead. Costs its own plan and the full safety checks: the driver would hold lit points and send them itself, which it may not do today.
- **BP3 · If the app hangs, may an ILDAWave board draw for up to about 150 ms instead of 100?** The board goes dark by itself 100 ms after the last points. A picture longer than that (3,000 points at 25,000, or 1,200 at 10,000) needs a dark point sent now and then to keep the board going. The add-on sends it only while the app is answering, so a hang still ends in dark. Blocks P1b, and P2 after it.
  - ★ A: yes. Costs up to 50 ms more light in a hang.
  - B: no. Pictures longer than 100 ms flicker on ILDAWave: about 0.4 s dark in 4.4 s, much as today.

Reply all ★, or name the ids you'd change.

## 1. Current behaviour (file:line)

**The loop,** `pull-loop` (`backend/streaming_engine.clj:552`), on the projector's own thread:

1. Ask the driver's `:buffer-state` (`:613`), then `pull-step` (`:514`). It gives a budget when the queue is under the target (Lead × scan rate), else when to ask again: 1 ms to one frame interval later.
2. With a budget, `send!` (`:572`) asks the frame provider and sends (`:626`).
3. **Keepalive:** 50 ms after the last send at 60 fps (`max-gap-ns`, `:111`), a frame goes out whatever is queued (`:627`).
4. **No room:** a frame longer than the room waits for the queue to drain (`:594`), unless the keepalive is due. Then `[]` goes instead (`:593`).
5. **Nothing lit:** `[]` adds nothing to an LSPS queue, so the queue is still under the target and the loop asks again at once. Only `PULL_MIN_GAP_MS` = 1 ms (`:106`) slows it down.

**What each driver does with it:**

| | FB3 | FB4 (TCP) | ILW | LSPS with replies |
|---|---|---|---|---|
| Knows its queue from | an estimate, drained by the clock (FB: `pacing.clj`) | the same | the same (ILW: `pacing.clj`), corrected by the web API | the bridge's reply, plus frames sent after the one it names (`output/lsps.clj` `buffer-state`) |
| Usable points | 3,713 (4,096 − 383) | 3,687 | 16,384 | the bridge's; 4,096 here |
| On `[]` | adds 383 blanks **behind** the queue (FB: `fb3/driver.clj:200`) | adds 20 (FB: `fb4/tcp.clj:201`) | CLEAR twice, forgets the queue, then blanks: the budget, at least 1,280 after a clear (ILW: `driver.clj:188`, `:225`) | the bridge decides; modelled as a flush |
| Counted but not sent | the held tail: the end of a frame, kept for a newer one to replace (`hold-size`, FB: `pacing.clj:221`) | the same | nothing | nothing |
| Left alone | the idle thread writes a blank just before the queue runs dry (FB: `fb3/driver.clj:373`) | a blank after 100 ms without a call from the app | the board goes dark and empties its queue **100 ms after the last points**, however many are queued (`docs/ilw-contract.md` A.4; `ILW_BLANK_TIMEOUT_US`, `ilw_protocol.c:55`) | the bridge goes dark after 1 s |

**Modelled:** a deterministic model of the loop and each queue, written from the code at the commits above and run from a temp folder. Lead 30 ms, 25,000 pts/s, 4.4 s, a provider that is always lit. "Dark" is time without light. No hardware, no threads, and not a speed measurement.

| Points | Device | Today: lit / dark sends, dark time, most queued before a send | Host change alone | This plan |
|---|---|---|---|---|
| 500 | all four | 220–222 / 0, no gaps, 29 ms | the same | the same |
| 1,853 | FB3 | 54 / 35, 521 ms, 98 ms | 60 / 0, none, 29 ms | 60 / 0, none, 29 ms |
| 1,853 | FB4 | 60 / 29, 23 ms, 77 ms | 60 / 0, none, 29 ms | 60 / 0, none, 29 ms |
| 1,853 | ILW | 87 / 3, 154 ms, 583 ms | 60 / 0, none, 29 ms | 60 / 0, 2 ms, 29 ms |
| 1,853 | LSPS | 83 / 20, 335 ms, 101 ms | 60 / 0, none, 29 ms | 60 / 0, none, 29 ms |
| 3,000 | FB3 | 31 / 59, 891 ms | 36 / 1, 217 ms | 37 / 0, none |
| 3,000 | FB4 | 38 / 74, 58 ms | 16 / 15, **3,034 ms** | 37 / 0, none |
| 3,000 | ILW | 84 / 10, 512 ms | 42 / 0, 400 ms | 37 / 0, 3 ms |
| 3,000 | LSPS | 66 / 65, 1,090 ms | 37 / 0, none | 37 / 0, none |

- **How good is the model?** At 1,853 points `verify-c.md` ran the app itself: ILW 83 / 3 and 596 ms, FB3 54 / 31 and 96 ms, LSPS 61 / 23 and 109 ms. The model gives 87 / 3 and 583, 54 / 35 and 98, 83 / 20 and 101. It has the shape and size right. LSPS's lit count is off, because a flush is a guess about the bridge.
- **ILW's 2 to 3 ms** in the last column is the dark points of the feed, 40 µs each.
- **Nothing lit, sends in 1 s:** LSPS 985, FB4 1,001, ILW 980, FB3 68. The review measured 556 and 640 on the real loop.

## 2. Root cause

1. **"Keep in touch" and "keep it fed" are one timer.** The resend is there so a stuck driver shows (C-5) and a device doesn't time out. Its only tool is a whole frame, which also feeds the queue.
2. **An empty frame has no length,** so a rule that waits for the queue to fill never waits.
3. **The resend hides four faults** in what the drivers report or need:

| | Fault | Where it shows without the resend |
|---|---|---|
| F1 | FB3 and FB4 count the held tail as queued. It leaves only with the next send. When it reaches the target, or leaves too little room, the queue never looks low enough | FB4 and FB3 at 2,250 points and more |
| F2 | ILW's board needs points every 100 ms, whatever it has queued | ILW at pictures over 100 ms |
| F3 | LSPS counts a frame lost on the network as queued until a later frame is named | 1 frame in 10 lost, 1,200 points, 5 s: 1,885 ms dark, 232 ms today |
| F4 | FB3's own idle blank keeps about 1 ms queued, so a frame as long as the whole buffer never fits | **Today already:** over about 3,690 points, FB3 draws one frame and stays dark. Such a picture is always cut to 3,713, so any longer one does this |

F4 is a model result and *unverified* on the real driver. P1a's first test decides it.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `pull-step` (`backend/streaming_engine.clj:514`) | moved unchanged, with its table test, and called by the new decision |
| `:await` of the frame signal (`animation/show_time.clj:747`, `await-tick` at `:727`) | the wait after an empty frame, used as `streaming-loop` does (`backend/streaming_engine.clj:475`). `create-driver-engine` (`:117`) already gives it to every engine, and `wake-waiting!` (`:803`) already ends it on Stop |
| `backend.dark-latch/generation` (`backend/dark_latch.clj`) | how the loop learns of a BLACKOUT, E-STOP or Stop press: one volatile read a pass. `engaged?` would miss a press released between two passes |
| `send-provided!`'s `prepare` (`backend/streaming_engine.clj:390`) | where a frame is sent, made empty or dropped. The sanitize call and its order aren't touched |
| `recording-driver`'s `:fifo` (`test/laser_show/output/recording_driver.clj`) | gains what `[]` does to the queue |
| FB3's idle rule and live clock (FB: `fb3/driver.clj:358`) | the pattern for ILW's feed |
| `run-points` (ILW: `driver.clj:188`) | already fills to the budget on `[]`; FB3 copies the rule |

## 4. Changes per namespace

**P1a, the Pangolin add-on**
- `pangolin.flashback.pacing` (`hold-size`, `:221`): two more caps, half the target and half of what the frame leaves of the capacity (F1). The capacity is a new parameter.
- `pangolin.flashback.fb4.connection` (`next-write!`) and `fb3.driver` (`send-frame!`, `:208`): pass it.
- `pangolin.flashback.fb3.driver`: `session-info` gives a frame limit 5 ms of points under the capacity (F4). `[]` with a budget writes enough blank transfers for it, at least one.

**P1b, the ILDAWave add-on**
- `ildawave.ilw.pacing`: **NEW** `feed-due?` `[{:keys [since-points-ms since-host-ms queued]}]`, pure.
- `ildawave.ilw.driver`: **NEW** daemon thread `ilw-feed-<host>`, started in `:open` and ended in `:close!`. When a feed is due and the lock is free, it sends one dark point at the last position and counts it (`sent!`, `:points-sent`). `:buffer-state` and `:send-frame!` stamp when the app last called.
- `docs/ilw-contract.md`: S-9 now allows that one point from the feed thread, a new S-12 gives the rule, S-11 mentions the stamp. W-3 (lit only from `:send-frame!`) stays.

**P2, this repo**
- `laser-show.backend.pull-pacing` (**NEW**, pure): the whole decision, from finding 15. A namespace of its own, because `streaming_engine.clj` is 878 lines and tests then need no thread.
  - `step`: today's `pull-step`, moved.
  - `dark-fill` `[rate lead-ms interval-ns]`: the points a dark queue is filled to.
  - `start` `[now-ns latch-gen]`: the loop's memory.
  - `next-move` `[memory ask]`: ask for a frame, wait until a time or a tick, or say dark to a queue that isn't moving.
  - `answer` `[memory move n-points]`: send the frame, send `[]`, or send nothing and wait.
- `laser-show.backend.streaming-engine`: `pull-loop` runs those. It keeps the memory in a volatile, stamps `:last-attempt-ns` once `:buffer-state` has answered, and drops the keepalive from the pull side. The push loop is unchanged.
- `laser-show.output.lsps`: `record-sent!` keeps when each frame went. `sent-after` leaves out a frame that a reply 20 ms younger still doesn't name (F3; **NEW** `LOST_MS` 20).
- `docs/OUTPUT_DRIVERS.md`: the text in 01-contract.md § 6.
- `plans/2026-11-25-manual-checks.md`: H32 (§ 8).

**Not touched:** `backend/multi_engine.clj`, `backend/dark_latch.clj` and every safety-stage file.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| the loop's memory (**NEW**) `{:dark? :tick :latch-gen :least :since-ns}` | a volatile in `pull-loop` | the projector's streaming thread | no |
| `:last-attempt-ns` (existing, engine `:stats`) | the engine's atom | the same thread, now on each ask | no |
| `:sent` (existing, LSPS session) `[[frame points at-ns] …]` | the session's atom | the same thread | no |
| ILW `:live-ns` (**NEW**) | the session, an `AtomicLong` | the streaming thread; read by the feed thread | no |

Nothing is in app state or a saved file.

## 6. Events and effects

None. The latch is already engaged on the dispatching thread before BLACKOUT, E-STOP or Stop is queued (`events/latching.clj`).

## 7. Data examples and invariants

In [01-contract.md](01-contract.md): § 2 the rule as a table, § 3 worked asks, § 4 the drivers' numbers, § 5 the invariants BP-1 to BP-10.

**What the user sees change, besides the flicker:**
- **The card:** a heavy picture still reads LOW. It no longer reads "limited by scan rate" (`views/components/rig_strip.clj:44`): sends then come as fast as the frames draw.
- **BLACKOUT to dark,** 1,853 points, median / worst over 16 moments of the press: ILW 24 / 46 → 8 / 16 ms, LSPS 21 / 43 → 7 / 15, FB3 89 / 136 → 66 / 99, FB4 83 / 118 → 66 / 99. Without the latch rule ILW and LSPS would get worse (73 and 69 worst), so that rule isn't optional.
- **A cue out of the dark** starts on its tick: 0 ms to its first send, 1 to 12 ms today.

### What it means for `sender-pool/plan`

- **Its results so far stand.** Its probe feeds every output 60 lit frames a second, about 17 ms each. Neither fault shows there.
- **Its E5 prototype and its P1 "turns"** should be built on `next-move`: a move is what a turn returns. Its `:until-ns` is the pool's due time. "Wait for a tick" isn't a time, so a pool needs the clock's `publish!` to submit those outputs (that plan's P3), or one interval as the due time.
- **`se/pull-step` moves** to `pull-pacing/step`: one name to change in its bench code.
- **Order:** this first. Turning the old loop into turns would copy both faults.
- **A dark output** goes from about 1,000 passes a second to 60. The plan counts no idle outputs, so that saving isn't in its numbers (*unverified* as CPU).

### What it means for `verify-output-lifecycle`

- **Triggers:** it changes the pull loop's steps in § 1.6a and a guard, so the model must be checked before and after.
- **Expected: no action changes and no Recorded cell moves.** `BufferStateReturns` already picks "a send or a park that `@running?` ends". The new wait for a tick is such a park, since `:wake!` ends it as it does for a push driver. The latch's ask and the "queue isn't moving" `[]` are sends. A lit answer that isn't sent is `SendSkipped`. Pacing and the queue's numbers are on its "Left out" list.
- **Text to update:** the rows `PullSeesRunning`, `BufferStateReturns` and `SendSkipped`, and "Left out" (the keepalive is now the push loop's only). Then the sync commit, on its own.
- **If a cell does move,** a wait was put where `@running?` doesn't end it. Fix the code, not the cell.
- `verify-safety-stage` also covers `streaming_engine.clj` (`send-provided!`). That fn doesn't change: expect exit 0, and move its sync commit.

### Other plans

- `2026-12-17-low-latency` (Proposed) is compatible and comes after. Its P2 asks the clock for a tick ahead of `:until-ns`. Its P1 deletes the held tail, which would replace F1's caps.
- `playback-latency-review` § 02's two-threshold refill changes only the level a queue is refilled at.

## 8. Tests (named test vars + fixtures)

**Pins, green on today's code and unchanged after:** `sent-frames-golden-test` (all), `streaming-engine-pull-test/pull-step-table-test` (moves with the fn), `pull-driver-fills-to-lead-test`, `pull-driver-gets-present-at-test`, `pull-stop-sends-dark-tail-test`, `pull-unknown-buffer-state-paces-like-push-test`, `lsps-test/header-carries-present-in-us-test`. In the add-ons: `fb3.driver-test/transfer-bytes-pin-test`, `fb4.tcp-test/one-frame-wire-bytes-pin-test`, ILW's `wire-test` vectors.

**Changed on purpose:** `streaming-engine-pull-test/pull-driver-keepalive-within-max-gap-test` and `pull-keepalive-never-overfills-test` pin a queue that never drains: one `[]` each 200 ms, not 50. `pacing-test/hold-size-test` (FB) and `fb3.driver-test/session-info-quantised-test` get the new caps.

**P1a** (red first)
- `pangolin.flashback.pacing-test/held-tail-never-reaches-the-target-test`: from an empty queue, budget 750, frames of 500 to 3,700 points.
- `pangolin.flashback.fb3.driver-test/a-frame-at-the-limit-fits-again-test`: F4, on the virtual clock of `streaming-on-a-virtual-clock-test`, with the idle rule running.
- `fb3.driver-test/empty-frame-fills-its-budget-test`: budgets nil, 1, 401 and 1,300 give 1, 1, 2 and 4 transfers.

**P1b** (red first, on `fake_board.clj`, which follows the firmware's timeouts)
- `ildawave.ilw.pacing-test/feed-due-table-test`.
- `ildawave.ilw.driver-test/a-picture-over-100-ms-plays-whole-test`: 3,000 points at 25,000, no board timeout.
- `driver-test/the-feed-stops-when-the-app-does-test`: no call for 50 ms, no more feeds; the board goes dark by itself.
- `driver-test/the-feed-sends-only-dark-test`: W-3.

**P2**
- **NEW** `test/laser_show/test_support/buffered_dac.clj`: FB3, FB4, ILW and LSPS as pure queues on a made-up clock, with § 4 of the contract's numbers. No threads or sleeps.
- **NEW** `laser-show.backend.pull-pacing-test`:
  - `next-move-table-test` and `answer-table-test`: contract § 2 and § 3.
  - `heavy-picture-on-each-dac-test`: 500, 1,853 and 3,000 points at 10,000, 25,000 and 30,000, per device: no `[]`, and never over the level plus one frame.
  - `nothing-lit-is-one-ask-a-tick-test`: per device, and FB3's idle thread never writes.
  - `blackout-reaches-the-dac-within-a-tick-test`: ILW and LSPS drop their queue; FB3 and FB4 finish it.
  - `a-queue-that-never-moves-test`, and `pacing-invariants-walk-test`: seeded frames, rates, Leads and presses against BP-1 to BP-10, `PULL_PACING_FUZZ_SEED(S)`.
- `laser-show.backend.streaming-engine-pull-test`, over the real loop; the first two are the red ones on today's code:
  - `pull-long-frame-never-overfills-test`: 1,800 points at 25,000 into 4,096 and 16,384.
  - `pull-dark-sends-once-a-tick-test`: a provider that gives nil.
  - `pull-cue-from-dark-goes-on-its-tick-test`; `pull-latch-press-sends-dark-now-test`; `pull-stop-ends-the-wait-for-a-tick-test`; `pull-full-queue-is-responding-test` (a 3 s queue, C-5 quiet).
- `laser-show.output.lsps-test/a-lost-frame-stops-counting-test`.
- `output-runtime-walk-test`: steps `:heavy-picture` and `:queue-stuck` for its buffered projector.

**By hand, at the integrator's gate:** `OUTPUT_WALK_SEEDS=200`, both TLC skills, both add-ons' suites against the new host, and two or more `reviewer` agents (one on stopping and BLACKOUT, one on the queue arithmetic). No frame's content changes, so no contact sheet.

**H32 · A heavy picture on a buffered DAC** (**NEW**, manual checks): on whichever DAC BP1 names, 2,500 and 4,500 composed points at 25,000. It draws without a dark gap, BLACKOUT goes dark without a visible trail, the card doesn't warn while dark for a minute, and an FB4 doesn't mind its keepalive between frames over 100 ms apart.

## 9. Out of scope / alternatives considered

- **Replace or refactor** (rule 12): refactor. The loop, its thread, errors, stop and tail stay. Only its decision moves out and changes.
- **Resend at 200 ms instead of 50:** the contract would allow it, but a picture over 200 ms still piles up, and the flood stays.
- **Keep 50 ms, but only when the frame fits:** still sends into a full queue, up to 600 ms of it on ILW.
- **A driver key for the longest gap a device allows:** the app would then have to send something that neither adds nor darkens. Only the driver has that, and § 1.10 already lets it send blank points.
- **Feed ILW from `:buffer-state`:** no new thread, but that call must do no I/O (S-11).
- **Leave the held tail out of `:queued-points`:** more honest, but then the room is wrong. `low-latency` removes the tail altogether.
- **Not here:** sending in pieces (BP2 B); showing "the queue isn't moving" on the card (item 2.8); drivers with no reply or estimate (LSPS as shipped), which stay on the push loop.

## 10. Lanes and merge order

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| fb | `buffered-pacing/p1` in the Pangolin add-on | `pacing.clj`, `fb3/driver.clj`, `fb4/connection.clj` | `pacing-test`, `fb3.driver-test`, `fb4.tcp-test` | – |
| ilw | `buffered-pacing/p1` in the ILDAWave add-on | `pacing.clj`, `driver.clj`, `docs/ilw-contract.md` | `pacing-test`, `driver-test` | BP3 |
| host | `buffered-pacing/p2` here | § 4's P2 files | `pull-pacing-test`, `streaming-engine-pull-test`, `streaming-engine-stop-test`, `lsps-test`, `output-lifecycle-test` | both are on their main |

fb and ilw run side by side. The host lane can build next to them, against the models, but lands last. It is one lane: the loop, its decision and the contract share one state shape.
