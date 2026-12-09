# Item 1: the slow projector's configuration cadence (investigation)

**Status:** Done, for the owner's decision (2026-12-08)   **Read at:** `d3a33a59` (origin/master)   **Item:** `plans/2026-12-08-test-pyramid-followups.md` §1

Every file:line is at `d3a33a59`. *Ran* marks what I ran; *Read* what I read.

## 1. What happens

**Reproduced** *(Ran)*: `clj -M:mac-arm:test-timing -v laser-show.backend.output-lifecycle-test/slow-projector-rate-test` at HEAD, 1 fail, 5 assertions. `Machine: Mac OS X aarch64, 8 cores, load 3.6, Java 25.0.5.0.3, no other busy JVM`. The test's own two rate checks pass; what fails is the fixture's `dac/violations` (`test/laser_show/backend/output_lifecycle_test.clj:36-45`), four times on the slow channel:

```
277752 µs / 271465 µs / 269458 µs / 270007 µs after the last configuration: it is present every 200 or 250 ms (Stream §2.2)   :seq 2..5
```

i.e. *every* slow frame after the first, and each of them **carries** the configuration itself.

### The trace

1. **The provider.** `slow-projector-rate-test` (`output_lifecycle_test.clj:542-553`) redefines `me/projector-frame` to `(Thread/sleep 250)` and return nil for `:slow`. It is called by the frame provider (`backend/multi_engine.clj:192-210`, `create-projector-frame-provider`) **on the engine's streaming thread**; nil becomes `(t/empty-frame)` in the loop (`streaming_engine.clj:371`). The show clock isn't started, so `clock-paced?` is false and the engine paces itself at 60 fps.
2. **The loop** (`backend/streaming_engine.clj:329-416`). One thread does everything in order: `park-until deadline` → `frame-provider` (here 250 ms) → `sanitize-frame` → `await-gap!` (no wait: the last send was 250 ms ago) → `send-frame!` → `deadline := (timing/next-deadline deadline now interval)`. Because the frame came more than an interval late, `next-deadline` (`common/timing.clj:37-46`) skips the missed ones and returns **now + 16.7 ms**. So each cycle is 16.7 ms parked + 250 ms in the provider (+ macOS's sleep overshoot of ~1-2 ms) + the send: **≈ 268-270 ms**; the first (277 ms) also pays the first call's warm-up. That is the 270-278 ms.
3. **The keepalive can't help.** The engine's longest-gap rule (`max-gap-ns`, `streaming_engine.clj:100-104`; `MAX_GAP_MS` 200, `:89-93`) only sets when the *next* loop iteration wakes. Nothing sends while the one thread is inside the provider. `docs/OUTPUT_DRIVERS.md:100` says so: "while the device is ready and **no call blocks**, `:send-frame!` is called about every 200 ms at the least".
4. **The driver** (`idn/driver.clj:72-81`, `config-due?`; `:130-155`, `send-frame!`). The configuration only ever goes out *inside a frame message* (`frame->packet-with-config`, `:110-115`); there is no other config-bearing message but the close (`send-close-pair!`, `:162-178`). A frame carries it when `age + one nominal interval (16 666 µs at 60 fps) ≥ 200 ms`. With frames 270 ms apart, every frame's age is ≥ 183 ms, so every frame carries it, 270 ms after the last one.
5. **The fake DAC** (the pinned `idn-mock-receiver` `eb3a1aa`, `src/idn_mock/wire.clj:68-72` and `:448-455`, an outside oracle). `config-resend-us` = 250 000, "the rule takes the larger" of 200 and 250. The gap check runs on every non-sequel, non-void, non-close message on an open channel, **with or without a config**, measured by the messages' own timestamps from the channel's previous config: "Stream §2.2 counts from one configuration to the next, so a late one breaks the rule too". A late frame that brings the config is still late. A **void** chunk is exempt from the check, and a void chunk *with* a routing config resets `:config-ts` (`route` runs for any routed message, `:442`, setting `:config-ts` at `:401`; the void branch returns that channel, `:476`).

### The driver's rule fails below 250 ms too (a finding beyond the test)

`config-due?` looks ahead by the **nominal** interval, not the real gap. While frames come at the interval, the next config is ≤ 200 ms - I + I later. When the real gap G is longer, the frame that is 183.3 ms or more after the config may be up to G later. *(Ran)* a scratch probe that walks `idn-driver/config-due?` itself over frames G apart at 60 fps (`/tmp/cadence/probe1.clj`):

| G (ms between frames) | config every | longest config gap |
|---|---|---|
| 16.7, 50, 60, 66, 67, 70, 80 | 3-12 frames | 183-240 ms |
| **84, 85, 90** | 3 frames | **252, 255, 270 ms** ✗ |
| 92, 100, 120, 124 | 2 frames | 184-248 ms |
| **126, 130, 150, 167, 180** | 2 frames | **252-360 ms** ✗ |
| 184, 200, 230, 250 | every frame | = G |
| **268** (this test) | every frame | **268 ms** ✗ |

So a 60 fps projector whose frames come 83.4-91.6 ms or 125-183.3 ms apart (a provider taking ~67-75 or ~108-167 ms while self-paced; about that much while clock-paced) breaks §2.2 with frames far under 250 ms apart. In general: safe only while each gap ≤ 250 ms - (200 ms - I) = 66.7 ms, or when steady in the bands that happen to divide. No test covers these bands: `driver_test.clj`'s timelines B-F use `:fps` equal to the gap (B: 150 ms at 20/3 fps), never a slow gap at a 60 fps nominal rate.

## 2. What the spec says

`docs/ILDA-IDN-Stream-rev002.pdf` (Revision 002, July 2025; text read with PDFKit, no transcription in the repo), **§2.2 Channel Configuration Header**, p. 10:

> "Further, specific requirements may have to be met depending on the use case. For example, on unreliable connections, where messages could be lost, the configuration **SHALL be present every 200ms or 250ms for recovery and plug and play**. On the other hand, configuration processing like decoder set up may consume significant resources. For this reason, changes SHALL not be done faster than 100ms per channel."

Around it:
- **§2.1, Chunk Type** (p. 9): "Messages with a chunk type of 'Void' do not carry a data section. These messages however **can have a configuration header** and can be used to open, configure or close a channel in case management is implemented separate from data streaming. Depending on the environment or session configuration, 'Void' chunks **can be used in keep alive messages** to prevent the automatic close of idle channels."
- **§3.3 Discrete Graphic Mode** (pp. 14-15; our mode, `stream.clj:327`, Once flag clear): "In case frames arrive slower than being processed, **the last frame is either repeated** or the scanning system is to wait for the next frame depending on the single scan flag … The producer SHALL not make assumptions on durations or frame repeat rates."
- **Hello §6.1** (`docs/IDN-Hello-2022-03-27-draft.pdf` p. 21): "A packet containing an IDN-Stream void channel message though is considered part of the stream … which keeps the connection and the session alive." **Hello §7.2** (p. 32): "For safety reasons, by default, the link SHALL time out after 1 second and close the connection. This, in turn, SHALL close the session and stop any output."

Nothing in §2.2 says what a consumer does when the configuration is late, and nothing says a slow or empty channel is exempt. The rule is conditional ("on unreliable connections", UDP is one) and its stated purpose is recovery (a lost config message) and plug and play (a DAC that joins mid-stream).

**The oracle matches the text.** `idn-mock-receiver@eb3a1aa` `wire.clj:68-72` takes the larger bound (250 ms) and measures config to config by timestamps, every message but void, sequel and close. That is a fair reading of "present every 250 ms": a late config is a gap however it is carried. Not to be loosened (AGENTS.md § Outside Oracles), and nothing here asks to.

## 3. When it started failing

*(Ran)*, each from a `git archive` copy under `/tmp/cadence/`, `clj -M:mac-arm:test-timing -v laser-show.backend.output-lifecycle-test/slow-projector-rate-test`:

| commit | what it is | result |
|---|---|---|
| `d4eca31f` (2026-12-02 04:45) | the in-repo fake DAC flags only a message **without** a config > 250 ms after the last | **green**, 0 failures, 5 assertions |
| `d3a34fed` (2026-12-02 04:51) | "fake-dac/check measures the config cadence from one config to the next" (`Oracle-change:` trailer) | **red**: 275 841, 279 577, 273 908, 270 494 µs |
| `d3a33a59` (HEAD) | idn-mock-receiver `eb3a1aa`, same rule | **red**: 277 752, 271 465, 269 458, 270 007 µs |

So it was green from the test's birth (`5dce1326`, 2026-11-16; the DAC check from `dd106de0`) until `d3a34fed`, and **the wire never changed**: with frames 270 ms apart every frame has carried the config since `2ef31a2c`. The old check passed only because it ignored a late message that brings a config. `d3a34fed`'s message names the two outage tests that now break `:config` on purpose and the Uni Bonn trace, but not this `^:timing` test, which CI doesn't run. `c6f67f90` (driver: look one interval ahead) and `7e21e7f2` (engine: a frame at least every 200 ms) came the same day and fixed the slow-*fps* and stopped-clock cases. Neither covers a *provider* that blocks the engine's one thread. `driver_test.clj:108-116` (timeline F) says "no engine sends frames that far apart", and this test is one that does. The cause doesn't depend on the machine: 250 ms of provider plus one 16.7 ms interval is over 250 ms on any machine.

`11e177c3` (`should-resend-config?` → `config-due?`) changed nothing on the wire; the item's "same rule" is right.

## 4. Real-world or synthetic?

**For gaps over 250 ms, the harm is small and mostly on paper.** With frames > 183 ms apart every frame carries the configuration, so a DAC that lost one, or joins late, recovers on the very next message, which is what §2.2's "for recovery and plug and play" asks for. In discrete mode the DAC repeats the last frame meanwhile (§3.3), so what is drawn is right: the slow projector's last frame. No consumer rule in either spec penalises a late config. Real DAC firmware's reaction: **unverified** (no hardware here; worth a line in `plans/2026-11-25-manual-checks.md` if the owner cares).

**The sub-250 ms bands are a real, if minor, driver bug** (§1 table). There, frames go out *without* a config for up to 360 ms, so a DAC that joins or lost the config waits that long, against the spec's 250. *(Ran)* a real engine on loopback at 60 fps with a provider that sleeps 70, 115 or 150 ms (scratch `cadence-probe-slow-provider-test` in `/tmp` copies; machine loaded, so the gaps are qualitative): master had 2, 5 and 4 config violations (gaps of 89-98, 134-146 and 169-185 ms; configs up to 278, 284 and 360 ms apart). The prototype below had 0, 0 and 0.

**What makes a real provider slow.** The frame provider runs on the engine's thread (`multi_engine.clj:192-210`). It reads the snapshot, forces the tick's composition delay if it is first (`frame_service.clj:583-595`: compose, the fit guard), and runs calibration effects and the safety clip (`multi_engine.clj:119-128`, `:164-190`). There is no disk I/O on that path (grep of `animation/`, `routing/`, `frame_service.clj`, `multi_engine.clj`). So a provider can be slow because of a heavy show on a slow laptop (>67 ms a frame is already a <15 fps show), the first frames after start while the JIT is cold, or a stuck effect (an infinite loop or a deadlock). A slow add-on driver doesn't count: it isn't IDN, and each engine has its own session. A stop-the-world GC pause stalls every thread, so **no** keepalive thread could cover one; nor could any of the options below.

**Today a stuck provider goes dark after 1 s**: no packet reaches the DAC, its link times out (Hello §7.2) and it stops output. That is the "a failure goes dark" invariant working through the DAC. Any keepalive that sends while the provider is stuck weakens it, unless it is bounded.

## 5. Options

| id | what changes on the wire | files (tier) | cost | risk |
|---|---|---|---|---|
| **A. Look ahead by the real gap** | `config-due?` adds the longer of the nominal interval and *the gap since the last frame* (the session keeps `:last-send-ns`). Configs come more often for slow sources; at a steady 60 fps the choice is unchanged (exact clock: frames 0, 12, 24, 36). | `idn/driver.clj`, `idn/driver_test.clj` (tier 2: wire format). Safety stage untouched. | ~15 lines + table rows + timeline G | Low. One more atom write per frame (use an `AtomicLong` or a volatile to avoid boxing; *unverified* on the scorecard). With fragmentation off, a frame near 0xFF00 that now carries the config loses a few points to `limit-points` more often (today on every 12th frame). |
| **D. The test states the limit** | none | `output_lifecycle_test.clj` (a `:skip`, as `engine_wire_test.clj:19-35` does, and asserts that only the slow channel breaks only `:config`, and that each of its frames carries one); `docs/OUTPUT_DRIVERS.md:100` and timeline F's docstring say a provider slower than ~233 ms (250 − one interval) can't meet §2.2 | ~25 lines | None on stage. It doesn't fix a gap of more than 250 ms, it records it. |
| C. Driver-owned void keepalive | New message: Void chunk (0x00) **with** the routing config, sent from a daemon thread in the session when ~200 ms pass with no config, while the last frame is younger than a bound B. The mock accepts it: a void is exempt from the gap check, and its routing resets `:config-ts` (`wire.clj:442`, `:476`) *(Read)*. | `idn/driver.clj`, `stream.clj` (a void+config packet), the walk test (a step), OUTPUT_DRIVERS (tier 2: wire plus driver lifecycle). `OUTPUT_DRIVERS.md:204` allows a driver thread. | A lock over timestamp, sequence and send (timestamps must stay monotonic, Stream §2.1); a closed flag so that no void follows the close pair (a routed void after close would **reopen** the channel); a 200-seed walk sweep | Medium. **Safety-adjacent**: voids keep the link alive, so a stuck engine goes dark at B + 1 s instead of 1 s, and the DAC repeats a frozen frame for that long. Needs the owner's yes on B. |
| B. Async provider in the engine | The engine sends the last frame again (or empty, after STALE_MS) while its provider runs | `backend/streaming_engine.clj` (a compose thread per engine, stop/reopen, stats, thumbnail), the walk test (tier 2: engine lifecycle) | Large: a thread handoff per frame on every projector's hot path | High. It could *tighten* safety (dark at 250 ms, like a stalled clock, S3) but makes a provider slower than 4 fps flicker. Too big for what it buys. |
| E. Change the test's provider (e.g. 100 ms) | none | the test | trivial | It hides the limit rather than stating it. With A, 100-200 ms providers become a good regression row, but in `driver_test`, not here. |
| F. Loosen the rule's bound | — | the oracle | — | **Not an option** (Outside Oracles). |

### ★ Recommendation: A + D

A fixes the part that is a real driver bug, cheaply and deterministically: frames under 250 ms apart always get the config within 250 ms. D records the part no driver rule can fix, a frame that takes longer than ~233 ms to make, the way the repo already records the 300 ms outages and timeline F. C stays open if the owner wants strict §2.2 even through a stall, at the cost of a safety bound (Q2).

### Prototype (A + D), *Ran*

In `/tmp/cadence/proto` (`git archive origin/master`; origin/master had moved to `0e81b1ab`, a gate-docs and scripts merge that doesn't touch `idn/`, `backend/`, these tests or `deps.edn`). The diff is in `/tmp/cadence/proto.diff` (driver + lifecycle test); the `driver_test` change is the `config-due?` table with a `last-send-ns` column (3 new rows: frames 90 ms apart at 180 and 90 ms, frames 150 ms apart) and a new `config-at-most-250-ms-apart-when-frames-come-slower-than-their-rate-test` (timeline G: 60 fps nominal, frames 90, 130, 150 and 180 ms apart, fake clock, `wire/check` empty).

- **Red first:** timeline G on master's driver (a `/tmp/cadence/red` copy) fails 4 of 4: configs 270 000, 260 000, 300 000 and 360 000 µs apart. That's a fake clock, so it doesn't depend on the machine.
- `clj -M:kondo --lint` on the three files: 0 errors, 0 warnings.
- `clj -M:mac-arm:test -n laser-show.idn.driver-test -n laser-show.backend.engine-wire-test`: **21 tests, 124 assertions, 0 failures** (timelines A-F, the 60 fps jitter seeds and the 300 ms outage unchanged).
- `slow-projector-rate-test`, 3 runs: **0 failures, 8 assertions** each.
  - `Machine: Mac OS X aarch64, 8 cores, load 7.6, Java 25.0.5.0.3, other busy JVMs: 46068 (211%), 46132 (354%). Not alone on the machine`
  - `Machine: Mac OS X aarch64, 8 cores, load 6.6, Java 25.0.5.0.3, no other busy JVM`
  - `Machine: Mac OS X aarch64, 8 cores, load 12.8, Java 25.0.5.0.3, other busy JVMs: 47054 (170%), 47209 (229%), 47227 (186%). Not alone on the machine`
  
  (Its pass/fail doesn't hang on timing: the slow channel's gaps are > 250 ms on any machine, and D asserts them.)
- The engine probe above: 0 config violations with 70, 115 and 150 ms providers (master: 2, 5, 4).

New assertions and what breaks them: timeline G fails if `config-due?` goes back to the nominal interval (shown red on master). D's `every? :config … slow port` fails if the fast channel or any other rule breaks, or if the slow channel's gaps ever come back under 250 ms on their own (then D's `(is (seq found))` should be dropped, which is a good signal). `every? :has-config?` on the slow channel fails if a slow frame ever goes without the config.

What a build adds that the prototype didn't: `docs/OUTPUT_DRIVERS.md:100`'s sentence ("IDN needs that to keep its configuration within 250 ms") gains "while each frame takes less than ~233 ms to make"; timeline F's docstring (`driver_test.clj:109-111`) stops claiming no engine sends frames that far apart; `:last-send-ns` as an `AtomicLong`; `laser-show.backend.output-runtime-walk-test` needs no new step (no lifecycle change), and `OUTPUT_WALK_SEEDS=200` isn't required for A + D.

## 6. Questions for the owner

**Q1. Slow frames under 250 ms apart.** When a projector's frames take 70-180 ms each to make (a heavy show on a slow machine), its IDN configuration today goes up to 360 ms without being resent, so a DAC that's switched on mid-show, or drops a packet, waits that long before it draws again (the spec says 250 ms).
- ★ **(a) Fix the driver's look-ahead (A).** Small, wire-only, deterministic test. Configs come more often for slow sources only. Recommended: it is a real bug and the fix is cheap.
- (b) Leave it. Free; the gap stays as long as 360 ms in those bands.
- Blocks: nothing else.

**Q2. Frames slower than 250 ms (a projector at under 4 fps, or a stuck effect).** Today each such frame carries the config, but late; the DAC keeps drawing the last frame meanwhile, and a stuck projector goes dark after 1 s when the DAC's link times out.
- ★ **(a) Accept it and say so (D).** The test asserts the limit, and the docs name it. Free; the app stays strictly out of §2.2 only while a frame takes >233 ms to make. Recommended: the harm is on paper (every late frame brings the config), and every fix moves the 1 s "stuck goes dark".
- (b) A void keepalive in the IDN driver (C), sent for at most B ms after the last frame. Strict §2.2 conformance through a slow frame. It costs a thread, a lock and a walk sweep, and a stuck projector then goes dark at B + 1 s instead of 1 s, showing a frozen frame meanwhile. Needs your B (e.g. 250 ms) and a `Safety-reviewed:` trailer.
- (c) The engine keeps sending while its frame is made (B), and blanks after 250 ms like a stalled clock. A stuck projector goes dark sooner, but a <4 fps projector flickers. Large: a thread handoff on every frame of every projector.
- Blocks: whether the item closes with A + D, or opens a tier-2 plan for C.

Reply all ★, or name the ids you'd change.
