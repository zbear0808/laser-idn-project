# Verify C: the overfilled buffered DAC, and the `subvec` leaks

**Status:** Review   **Checked against:** `853fac6b` (the worktree's HEAD `7ebc6408` has no `src/` change since)

Severity: High / Med / Low, as in the area reports. Paths are under `src/laser_show/` unless they start with another folder.

*Ran* is a one-shot headless probe (`-M:mac-arm:dev:test-ui-headless:probe`, scripts in the temp folder `…/T/opencode/verify-c/`): the app in test mode, a real cue on the grid, the real show clock and output runtime. Three buffered outputs drew the same cue:

- **ILW:** the ILDAWave add-on's real driver, sending UDP to loopback.
- **FB3 model:** the Pangolin add-on's real `pacing` namespace with FB3's numbers (buffer 4,096, margin 383, a 383-point blank for `[]`). No USB, and the held tail left out.
- **LSPS:** the built-in driver, with a loopback bridge written for the probe that replies as `docs/OUTPUT_DRIVERS.md` § 3.7 says, capacity 4,096.

Timings come from a shared machine: read them as behaviour, not speed. No hardware.

## Verdicts

| Item | Verdict | Severity |
|---|---|---|
| 1. A picture over 50 ms overfills a buffered DAC, then gets dark frames | Confirmed; three details corrected | **Med** (report: High) |
| 2a. `output/lsps.clj:216` keeps an entry for every frame sent | Confirmed | **Med** |
| 2b. `state/history.clj:379` undo cap frees nothing | Confirmed | **Low** |
| 2c. `input/midi_clock.clj:28` keeps every tick | Confirmed | **Low** |
| 2d. Other sites in `src/` | None found | – |

## 1. The overfill: confirmed, Med

**The mechanism is as reported** (*Read*, `backend/streaming_engine.clj`):
- `max-gap-ns` (`:111-115`) is 50 ms at 60 fps.
- `:623` sends a whole frame whenever that much time has passed since the last send, however full the queue is. `point-budget/fill` never shortens a frame.
- Once the frame is longer than the room, the `:prepare` branch at `:588` turns the keepalive into `[]`.
- A frame that plays for longer than 50 ms therefore adds more than drains.

**End to end** (*Ran*). Six 512-point items in one cue: 3,090 points composed, 1,850 after the default fit guard, 1,853 sent. Lead 30 ms, default fit settings:

| Output | Rate | Lit / dark sends in about 4.4 s | Most queued before a send | First dark, then every |
|---|---|---|---|---|
| ILW | 25,000 | 83 / 3 | 596 ms | 1.4 s, then 1.4 s |
| ILW | 30,000 | 84 / 1 | 485 ms | 2.7 s |
| FB3 model | 25,000 | 54 / 31 | 96 ms | 0.2 s, then 0.10–0.15 s |
| FB3 model | 30,000 | 69 / 17 | 71 ms | 0.2 s, then about 0.25 s |
| LSPS, replies on | 25,000 | 61 / 23 | 109 ms | 0.2 s, then 0.15–0.2 s |
| LSPS, replies off (default) | 25,000 | 124 / 0 | push loop, not this path | never |

Controls: one item (513 points) and four items (2,060 points, thinned to 1,250) stayed at or under 29 ms with no dark send on all three.

**Is the test FIFO a fair model?** Yes for the growth, no for what follows a dark frame.
- **Growth:** the recording driver drains by the clock at the scan rate and adds each frame's length. So do the real estimates: `ildawave/ilw/pacing.clj` `drained`/`sent!`, and `pangolin/flashback/pacing.clj` `drained`/`add!`. Neither add-on reads a queue depth from the device, apart from ILW's correction for lost points.
- **After `[]`:** the test FIFO adds nothing and keeps its queue. The real drivers don't do that:
  - **ILW** sends CLEAR twice, forgets its queue, and sends blanks up to its start floor: 1,280 points, about 51 ms at 25,000 (`ildawave/ilw/driver.clj` `send-frame!`, `run-points`). So darks are far rarer than the report's 9 in 3 s, but each throws away about 0.6 s of queued picture and shows about 51 ms of black.
  - **FB3** queues a 383-point blank *behind* what is queued (`fb3/driver.clj:200-206`), about 15 ms at 25,000. **FB4** queues 20 points, under 1 ms (`fb4/driver.clj:261-269`, `fb4/tcp.clj` `blank!`). Neither has a flush.
- **Capacity:** the report's 16,384 is ILW's real ring. FlashBacks hold back a margin: FB3 has 3,713 usable points.

**Corrections to the report**
1. "Dark frames in the middle of it" holds for ILW, and for an LSPS bridge that flushes on `[]`. On FB3 and FB4 the blank lands after the whole queued frames, not inside one. FB4's is probably invisible (*Read*, no hardware).
2. "The contract asks for 200 ms here, not 50" is wrong. The doc says *at least every* 200 ms, § 1.4 and § 3.2 name 50 ms at 60 fps, and `pull-driver-keepalive-within-max-gap-test` asserts one each 50 ms. The interval is deliberate. The fault is sending a whole frame when the queue is already over its target.
3. "Up to half a second late" is ILW only. FB3 is bounded by its capacity, about 150 ms at 25,000.

**Do shipped defaults reach it?** Default *settings* do, with heavy content.
- With the guard at 20 fps and a 60 % floor, the composed picture must pass `rate / 20 / 0.6`: 2,083 points at 25,000 pts/s, 2,500 at 30,000 (ILW's default rate). It is less when the guard can't thin enough (corners, dwells, blanks), when min fps is set lower, or when calibration adds points.
- Default *content* doesn't. Every preset at its defaults makes 257 points or fewer (*Ran*; the ILDA preset has no file by default), and an SVG import is held to 1,000 (`animation/svg.clj:27`). It takes several layered cues, several zones on one laser, or a dense ILDA file.
- The card already reads LOW in this state (13 fps at 25,000, 16 at 30,000: *Ran*).

**Which drivers:** ILW, FB3, FB4 (TCP and UDP) and LSPS with "Read bridge replies" on. Not IDN, and not LSPS as shipped (`:listen-replies?` defaults to false, `output/lsps.clj:73`). So the only built-in route is opt-in; the rest are separately installed add-ons.

**Not in the report:** a FlashBack can't be flushed, so BLACKOUT and E-STOP take effect behind a full queue: up to about 150 ms instead of about 30 ms plus a frame. *Read*, unverified on hardware.

**Does another branch change it?** No (*Ran*, `git diff origin/master...<branch>`). `output-start/q4` changes only one line, in `output_runtime.clj`. `cue-groups/plan`, `one-at-a-time/build`, `playback-latency-review/review`, `render-cadence/probe` and `sender-pool/plan` don't touch `streaming_engine.clj`. `output-lifecycle-fixes/plan` has no commits. `playback-latency-review` § 02 proposes a two-threshold refill experiment that leaves the keepalive as it is.

**Why Med:** the fault is real, reproduces through the real app path and has no guard. But it needs a picture already below the laser's own minimum fps and flagged LOW, on an opt-in or add-on driver, and it fails dark. It would be High if those add-ons are the owner's main output. M1 step 3 (a queue above its target isn't due) is the right fix. M1's first test should model ILW's CLEAR and FB3's queued blank as well as a FIFO that ignores `[]`.

## 2. The `subvec` windows

**The pattern is real** (*Ran*). `conj` on a `subvec` view appends to the vector underneath and only moves the view's end, so entries before its start stay reachable. `(vec view)` returns the same view, so it doesn't help.

### 2a. `output/lsps.clj:212-216`, `record-sent!`: confirmed, Med
- **What is kept:** `[frame-no point-count]`, two numbers. **Not a frame.** *Ran:* 1,000,000 sends left a 64-entry window over 1,000,000 entries, 118 bytes each.
- **When:** every send, replies on or off (`:230`), though only `buffer-state` reads it.
- **What resets it:** a new session only, since `open` makes the atom (`:200`): Stop, a restart after a setting change, or a reopen. New, Open, BLACKOUT and a failed send don't.
- **How much:** in the running app the count passed the window and kept growing (*Ran*: 55 a second, playing or idle). At 60 a second that is 1.73 million entries and about 200 MB per LSPS projector in 8 hours. The report's 1.7 million is right.
- **Worse with replies on and nothing playing:** 640 entries a second (*Ran*), because finding 2 of the output report sends empty frames as fast as it can. That is about 270 MB an hour, about 2 GB in 8 hours, for one projector.
- **Why Med:** it is in a built-in driver at default settings, grows for the whole show and is never freed while streaming. It takes a long show, several projectors or replies on to exhaust the heap.
- **Fix:** copy the window when trimming, `(into [] (subvec sent 1))` (64 small entries), or use a fixed ring. Record only with `:listen-replies?` on. Test that the backing stays bounded, not only the count.

### 2b. `state/history.clj:376-380`, `cap-stack`: confirmed, Low
- **What is kept:** a whole undo snapshot, but it shares structure with the live document. *Ran:* 20,000 edits of one parameter left 50 steps over 20,000 snapshots, about 1.1 KB each. An edit that rebuilds a large value (a long recorded curve) or deletes a show keeps that data too.
- **Through the real pipeline** (*Ran*): 130 renames of a projector gave 50 steps over 130.
- **What resets it:** New and Open (`state/persistent.clj:249`). A backfill also does, by accident, since `backfill-history` rebuilds with `mapv` (`:327`; *Ran*): a scan that finds or changes a projector, or opening a show that needs normalising. Undo doesn't. A coalesced step and a gesture add one entry, not one per event.
- **Why Low:** it grows only with hand edits. A thousand is about 1 MB. The "50 snapshots" cap is still untrue.
- **Fix:** `(into [] (subvec …))` in `cap-stack`, which covers `pop-redo` as well.

### 2c. `input/midi_clock.clj:27-28`: confirmed, Low
- **What is kept:** one timestamp a tick. *Ran:* 1,000,000 ticks left 25 over 1,000,000, 29 bytes each.
- **How much:** at 120 BPM, 172,800 an hour: about 5 MB an hour, 40 MB in 8 hours.
- **What resets it:** a gap of 500 ms or more in the clock (*Ran*). Gear that sends clock all the time never gives one. New and Open don't.
- **Fix:** the same copy, 25 entries.

### 2d. Other sites: none found
*Read:* every `subvec` in `src/`, plus `take-last`, `drop-last` and `pop`. A leak needs a view whose start moves forward, `conj` onto it, and a home that outlives the call.

| Site | Why it isn't one |
|---|---|
| `backend/output_runtime.clj:165` | The closest: a queue that takes from the front and `conj`es at the back. Taking the last entry gives the shared empty vector, `:stop` replaces the queue (`:318`), and each command submits one run, so it drains |
| `state/history.clj:532` | Starts at 0; it only drops the end, which the next push overwrites |
| `common/util.clj:168`, `:174` | Copy into a new vector |
| `timeline/automation.clj:266`, `:298` | Start at 0: the backing never passes the curve's longest length by more than a point |
| `timeline/automation.clj:367-368` | Fresh vectors from `filterv` and `vec`, trimmed once per edit |
| `events/safety_guard.clj:314` | Starts at 0, a short list |
| `animation/svg.clj:585` | Local to one import, and shrinks |
| `views/components/list.clj:226`, `timeline/automation.clj:200` | One fixed short vector |
| `triggers/tap_tempo.clj:32`, `timeline/recording_takes.clj:699` | `(vec (take-last …))` copies, because `take-last` gives a seq |
| The rest (views, `routing/`, `timeline/`, `shows.clj`, `generators.clj`) | Slices read or copied within one call |

The two add-ons' `subvec` uses in `src/` are slices within one call too.

One shared "last n" helper beside `common/util.clj:164` would fix all three sites. `test/laser_show/output/recording_driver.clj` `conj-kept` already does it the right way.
