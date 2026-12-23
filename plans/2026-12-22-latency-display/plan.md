# Latency display: each output's whole frame time, per driver

**Status:** In progress (2026-12-22: built on `latency-display/build`, b42371e8..4b793139; in the gate)   **Last verified against:** `f48d2485` (host); laser-show-pangolin-addon `fdba087`
**Depends on:** none   **Supersedes:** the profiling part of `plans/2026-12-03-improvement-review/04-output-pipeline.md` QW5 (#13: "Effects" always 0, the "Send" ring mixing every driver under an IDN name)   **Related findings:** 04-output-pipeline #13; 2026-12-17-latency-bench §2; 2026-12-21-sender-pool (on branch `sender-pool/plan`, rewrites `streaming-loop` and `pull-loop` into turns)

Tier 2: it edits the engine's send path (`send-provided!`, `streaming-loop`, `pull-loop`), though no byte on any wire changes and no driver API changes.

## Start here

The owner wants the latency numbers to count the whole path of a frame: the show clock rendering it, the projector's frame (compose, calibration, safety zone), and the driver building its packet and handing it to the OS or USB stack. One number per output driver: IDN, FB3, FB4, ILW, LSPS, any add-on's.

Today the status bar's "Total" is only the show clock's cue rendering, and "Send" is one ring that mixes every projector and every driver (§1). This plan times each send in three parts (render, frame, send), keeps a ring per projector, and shows one total per driver, with a buffered driver's device queue next to it.

**Decisions (owner, 2026-12-22):** Q1-Q5 as ★; Q6 **B**: the numbers show for every user, not only in dev mode, in the status bar and the preview header. And: measure what the monitoring itself costs on the frame path (§8 Cost).

P1 and P2 are built on one branch, `latency-display/build` (they share `:frame-stats`'s shape): P1 b42371e8, P2 7a20b19c, fixes 22496901, e0fdfdbf, 4b793139. See As built (§12).

**Next is** the gate on `latency-display/build`, then the land.

## 1. Current behaviour (file:line)

**What the status bar shows** (dev mode only, `views/status_bar.clj:240`): six items, `frame-stat-items` (`status_bar.clj:106-112`): Base, Effects, Total (avg), p95, max, Send. `frame-stats-texts` (`:114-134`) formats the snapshot's `:frame-stats`; `redraw-frame-stats!` (`:136-145`) draws them every `show-time/frame-stats-interval-ms` (250 ms, `animation/show_time.clj:86`) from the newest tick, never from app state.

**Where the numbers come from:**

| Shown | Key | Measured | Where |
|---|---|---|---|
| Base | `:avg-base-us` | the show clock's `render` of every playing cue: `t0` → `render-ns` | `services/show_clock.clj:88-115`, recorded by `record-render!` `:71-75` |
| Effects | `:avg-effects-us` | nothing: always 0 (`:effects-time-us 0`, `show_clock.clj:75`) | 04-output-pipeline #13 |
| Total, p95, max | `:avg-latency-us` … | Base + Effects, so Base again | `frame_profiler.clj:76-107`, `show_clock.clj:117-125` |
| Send | `:avg-idn-us` … | per engine send: `(produced − produce-start) + (sent − send-start)`: the frame provider, the sanitizer and `:send-frame!` | `backend/streaming_engine.clj:388-401`, `profiler/record-idn-streaming!` `frame_profiler.clj:40-48` |
| preview header "µs/frame" | `:avg-latency-us` | Base again | `views/components/preview.clj:427-433` |

**What each misses:**
- "Total" leaves out the rest of the tick before publish: `show-time/step`, `routing-step` (`show_clock.clj:177`), `stats-step` (`:137`) (`tick!` `:208-260`). It also leaves out everything on the streaming thread: the laser's compose (lazy, `frame-service/laser-frames` `services/frame_service.clj:571-580`, deref'd by the engine), calibration and the safety zone (`multi_engine.clj:264-288` `create-projector-frame-provider`), the sanitizer and the driver's packet build and write.
- "Send" pools every engine into one ring of 1000 (`frame_profiler.clj:14-21`), and `frame-stats` reads its last 60 samples (`show_clock.clj:119`, `TICK_HZ`). With an IDN laser and an FB3 laser, its average is a blend of the two, weighted by who sent more (a pull engine can send far more often than 60/s, `PULL_MIN_GAP_MS` 1, `streaming_engine.clj:106`).
- No number adds them up, so the one people read ("Total") is the smallest part.

**Per-engine stats that exist but aren't shown:** `Stats` (`streaming_engine.clj:45-63`) keeps `:tick-to-send-us` (`:at-ns` of the tick → `sent`, EWMA, `update-stats` `:296-334`), push loop only (the pull loop passes `(constantly nil)`, `:558`), and `:lead-us` (the device queue's depth the last pull step saw, `pull-step` `:504-532`, written at `:606`). `output_runtime/observe` (`backend/output_runtime.clj:240-246`) reads them; `projector-status` shows only `:fps` and the fit.

**What "send" ends at, per driver** (all synchronous inside `:send-frame!`, so the host can time every driver the same way):

| Driver | `:send-frame!` | Returns when |
|---|---|---|
| IDN | `idn/driver.clj:100-121`: `stream/write-message!`, then `hello/send-packet-to` (`idn/hello.clj:65`) | `DatagramSocket.send` returned: the kernel has the datagram |
| LSPS | `output/lsps.clj:218` | the UDP send returned |
| FB4 (add-on, `:pangolin/fb4`) | `pangolin/flashback/fb4/tcp.clj:223-249` (TCP) | the socket writes returned: the kernel's send buffer has the E02s |
| FB3 (add-on, `:pangolin/fb3`) | `pangolin/flashback/fb3/driver.clj:208-246` | `libusb_bulk_transfer` completed (it blocks, up to `:write-ms` 1000) |

None of the numbers include the bytes' time on the cable or the DAC's own buffering: a buffered driver's lead (30 ms by default) or IDN's frame mode (latency-bench report §2). For FB3, FB4 and ILW that queue is most of the light's delay, and the engine already knows its depth (`:lead-us`).

## 2. Root cause

The timings were added one at a time for the show clock (render) and for IDN (send), and never joined: the render is recorded per tick on the clock thread, the send per frame on each streaming thread, with nothing linking a send to the tick it drew. The send ring has no key, so it can't be split by driver.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `show-time/publish!` numbers each tick (`animation/show_time.clj:624-633`); `stamp` puts `:tick` and `:at-ns` in each frame's meta (`multi_engine.clj:146-149`) | the join key: a send's sample carries its frame's `:tick`; the tick's render time is looked up by it. `stamp` is unchanged |
| `produce-start` (`streaming_engine.clj:479`, `:563`), `produced`, `send-start`, `sent` (`:392-396`) | three of the four timestamps already exist; one is added after the frame provider returns |
| the ring with an `AtomicLong` index (`frame_profiler.clj:14-21`, `:40-48`, `:58-67`) | the pattern for each per-projector ring, and the tick ring: one sample object per record, nothing copied |
| `stats-step` every 250 ms into the snapshot's `:frame-stats` (`show_clock.clj:137-145`), `clock-view/ext-clock-redraw` (`status_bar.clj:147-167`) | same cadence, same path to the view: no app state |
| `pull-step`'s `:lead-us` (`streaming_engine.clj:504-532`) | the queued time shown next to a buffered driver |
| `display-name` (`output/driver.clj:294-296`, private) | made public: the driver's label ("IDN", "FB3", "FB4", "ILW", "LSPS") |

## 4. Changes per namespace

**P1: measure** (one commit per bullet group)
- `laser-show.profiling.frame-profiler` (existing, `profiling/frame_profiler.clj`):
  - **NEW** `record-tick!` `[tick started-ns at-ns]`: one tick's render time (from `tick!`'s first line to its publish), into a tick ring of 1000.
  - **NEW** `send-ring` `[driver-id projector-id label]`: the ring for one projector, made once and kept by key (`[driver-id projector-id]`, bounded by the rig).
  - **NEW** `record-send!` `[ring tick taken-ns frame-ns send-ns sent-ns queued-us]`: one send's sample.
  - **NEW** `recent-stats` `[now-ns]`: copies the tick ring and every send ring and calls `latency/summarize`.
  - Delete `record-idn-streaming!`, `get-idn-samples`, the IDN ring, `record-frame-timing!`, `get-samples`, `get-recent-stats` and their `!samples` queue (callers: `show_clock.clj:75`, `:119`, `streaming_engine.clj:399`, `test/laser_show/perf/stress_test.clj:232`, `docs/PROFILING.md:38`).
- `laser-show.profiling.latency` (**NEW**, pure): `summarize` `[ticks sends now-ns window-ns]` → the `:frame-stats` map (§7). Its own namespace so the arithmetic is tested without rings or threads.
- `laser-show.backend.streaming-engine` (existing):
  - `create-driver-engine` (`:117`): **NEW** key `:latency`, `(profiler/send-ring driver-id id (driver/display-name …))`.
  - `streaming-loop` (`:479-483`) and `pull-loop`'s `send!` (`:562-577`): take `provided` (`System/nanoTime`) right after `frame-provider` returns and pass it to `send-provided!`; the pull loop also passes the step's `:lead-us` as `:queued-us` (push: nil).
  - `send-provided!` (`:388-401`): `record-send!` in place of `record-idn-streaming!`: `frame-ns` = provided − produce-start, `send-ns` = (produced − provided) + (sent − send-start), `taken-ns` = produce-start. The `sanitize-frame` call (`:391`), its arguments and its place are unchanged; `prepare`'s wait (`await-gap!`) stays outside both parts. Nothing is recorded for a frame `prepare` drops, a recovery frame or a dark tail (they don't go through `send-provided!`'s record).
- `laser-show.services.show-clock` (existing):
  - `tick!` (`:208`): **NEW** `started` (`System/nanoTime`) on its first line; after `publish!`, `(profiler/record-tick! (:tick snapshot) started (:at-ns snapshot))`. `started`, not the `now-ns` argument, because tests pass a made-up `now-ns`.
  - `record-render!` (`:71-78`): keeps only the JFR event.
  - `frame-stats` (`:117-125`): `(profiler/recent-stats (System/nanoTime))`.
- `laser-show.output.driver` (existing): `display-name` (`:294`) becomes public, with a docstring.

**P2: show** (always, Q6 B)
- `laser-show.views.status-bar` (existing):
  - `status-bar` (`:225-244`): `frame-stats-status` for every user, not only under `subs/dev-mode?`. The Latency value is `:shrink?` (it gives way with the output's health when the bar is narrow, all of it in its tooltip).
  - `frame-stat-items` (`:106-112`): two items, `[:render "Render"]` and `[:outputs "Latency"]`, ids `status-frame-render` and `status-frame-outputs`.
  - `frame-stats-texts` (`:114-134`): returns `{:render :outputs :outputs-tooltip}` (§7); times in ms with one decimal.
  - `redraw-frame-stats!` (`:136-145`): also sets the outputs value's tooltip text.
  - `format-us` (`:102`): replaced by **NEW** `format-ms`.
- `laser-show.views.components.preview` (existing): `frame-stats-label` (`:427-433`) per Q3; `preview-grid-header` shows it for every user.
- `docs/PROFILING.md`: what each part counts, and that the send ends when the OS or USB stack has the bytes.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| the tick ring | runtime (`frame-profiler`, `defonce`) | the show clock thread, `tick!` | no |
| send rings `{[driver-id projector-id] ring}` | runtime (`frame-profiler`, `defonce` atom of rings; each ring an `AtomicReferenceArray` + `AtomicLong`) | the map: `create-driver-engine` (any thread that makes an engine); each ring: its engine's streaming thread only | no |
| engine `:latency` | the engine map, beside `:stats` | `create-driver-engine` | no |
| snapshot `:frame-stats` (new shape, §7) | the show clock's published snapshot | `stats-step`, every 250 ms | no; never app state (`show_clock_test/app-state-is-quiet-while-a-cue-plays-test` keeps that) |

A projector removed from the rig leaves its ring; its samples fall out of the 1 s window, so it drops off the display. A rebuilt engine for the same projector reuses the ring.

## 6. Events and effects

None. No event, effect or handler changes: the numbers go from runtime rings to the snapshot to a redraw, as now.

## 7. Data examples and invariants

**A send's sample** (one per send that returned, NEW record `SendSample`, primitive fields):
```clojure
{:tick 9120 :taken-ns 5000300000 :frame-ns 610000 :send-ns 340000 :sent-ns 5001250000 :queued-us nil}
```
**A tick's sample:** `{:tick 9120 :at-ns 5000120000 :render-ns 2100000}`

**Per send:** render = its tick's `:render-ns`; total = render + frame + send; wait = `taken-ns − at-ns` (how long the tick sat before the engine took it; not in total, Q1).

**`summarize` → `:frame-stats`:**
```clojure
{:render {:avg-us 2100.0 :p95-us 3400.0 :max-us 6100.0}
 :outputs [{:driver-id :idn :label "IDN" :projectors 2 :sends-per-s 120.0
            :total {:avg-us 3050.0 :p95-us 4100.0 :max-us 7200.0}
            :frame-us 610.0 :send-us 340.0 :wait-us 180.0 :queued-us nil}
           {:driver-id :pangolin/fb3 :label "FB3" :projectors 1 :sends-per-s 61.0
            :total {:avg-us 3600.0 :p95-us 5200.0 :max-us 9000.0}
            :frame-us 700.0 :send-us 820.0 :wait-us 8100.0 :queued-us 29400.0}]}
```

| Input (window 1 s) | Output |
|---|---|
| no ticks, no sends | `nil` |
| ticks, no sends (nothing streaming) | `{:render {…} :outputs []}` |
| one IDN send, tick 7 render 2.0 ms, frame 0.5, send 0.3 | IDN total avg 2.8 ms, frame 0.5, send 0.3 |
| two FB3 projectors, sends of totals 3 and 5 ms | one FB3 row, `:projectors 2`, total avg 4.0 |
| a send whose tick isn't in the tick ring, or has no tick | left out of every number |
| a send older than the window | left out; a driver with none left has no row |

**Invariants:**
- Every number in a row comes from that driver's sends in the window; two drivers never share a sample.
- total ≥ render, frame and send, each; wait is never in total.
- Rows sort by label; a row only for a driver with a send in the window.
- Recording a send allocates one sample and copies nothing (as `record-idn-streaming!` does now).
- `summarize` never throws on an empty, partial or torn ring.

**Status bar texts** (every user):
- Render: `2.1 ms (p95 3.4, max 6.1)`
- Latency: `IDN 3.1 ms · FB3 3.6 ms +29 ms queued · FB4 3.9 ms +30 ms queued` (Q2)
- Latency tooltip, one line per driver: `FB3, 1 laser, 61 sends/s: 3.6 ms (p95 5.2, max 9.0) = render 2.1 + frame 0.7 + send 0.8; waited 8.1 ms for its laser's thread; 29.4 ms queued on the device`

## 8. Tests (named test vars + fixtures)

- **NEW** `laser-show.profiling.latency-test/summarize-examples-test`: the §7 table, as data.
- **NEW** `laser-show.profiling.latency-test/summarize-invariants-test`: a seeded walk of random rings (`LATENCY_FUZZ_SEED`, `LATENCY_FUZZ_SEEDS`, shrunk with `laser-show.test-support.walk/shrink`) against the invariants.
- `laser-show.profiling.frame-profiler-test/recording-an-idn-sample-allocates-only-the-sample-test` → **NEW** `…/recording-a-send-allocates-only-the-sample-test` (same bound, 512 bytes); `…/idn-samples-keep-the-last-1000-test` → **NEW** `…/send-rings-keep-the-last-1000-test`; `…/recording-a-frame-sample-copies-none-of-the-kept-test` and `…/frame-samples-keep-the-last-1000-test` → **NEW** `…/tick-ring-keeps-the-last-1000-test`.
- **NEW** `laser-show.backend.streaming-engine-test/sends-record-each-part-test`: a recording driver whose `:send-frame!` parks 2 ms and a provider that parks 1 ms; push and pull: send-ns ≥ 2 ms, frame-ns ≥ 1 ms, samples = `:frames-sent`, the pull sample has the step's `:queued-us`.
- **NEW** `laser-show.backend.streaming-engine-test/recovery-and-dark-frames-record-nothing-test`.
- `laser-show.backend.output-runtime-walk-test`: **NEW** check in `check-off`: no send of the walk's projectors is timed while streaming is off (after a stop or `drain!`). That a ring holds one sample for each `:frames-sent` is `sends-record-each-part-test`'s and `recovery-and-dark-frames-record-nothing-test`'s.
- `laser-show.services.show-clock-test/snapshot-carries-the-beat-and-the-stats-test` (`show_clock_test.clj:660-675`): redefs `profiler/recent-stats`, new shape. **NEW** `…/tick-records-its-render-time-test`. `…/app-state-is-quiet-while-a-cue-plays-test` unchanged.
- `laser-show.views.status-bar-test/frame-stats-texts-test` (`status_bar_test.clj:73-91`) rewritten to the §7 texts; `…/status-text-is-13-px-test` (`:66-71`): 2 items, not 6.
- `laser-show.views.components.preview-test/frame-stats-label-test` (`preview_test.clj:33-39`).
- `laser-show.ui-test.streaming-status-test/status-bar-labels-are-never-cut-off-test` (`^:os-specific`, `streaming_status_test.clj:84`): redefs the new stats; waits on `#status-frame-outputs`.
- `test/laser_show/perf/stress_test.clj:232`: reads the per-driver rows.
- `laser-show.views.status-bar-test/dev-stats-only-in-dev-mode-test` → **NEW** `…/frame-stats-for-everyone-test`; `laser-show.views.components.preview-test/frame-stats-only-in-dev-mode-test` → **NEW** `…/frame-stats-for-everyone-test`.

**Cost** (the owner asked what the monitoring costs; numbers go in "As built"):
- Allocation: `clj -M:mac-arm:test scorecard` before P1 (at `f48d2485`) and after. The tick metrics run `tick!`, so they see `record-tick!` and the 250 ms `recent-stats`; any rise is explained or removed, not baselined.
- Time, on a quiet machine (the test runner's `Machine:` line): a probe at the commit before and after, ns per call of what runs per send (old `record-idn-streaming!` against `record-send!` with its added `nanoTime`), per tick (old `record-frame-timing!` against `record-tick!`), and per 250 ms (old `get-recent-stats 60` against `recent-stats` over 4 rings of 1000), set against the 16.7 ms frame.

## 9. Out of scope / alternatives considered

- **Splitting the packet build from the write** inside a driver: needs a new key in `:send-frame!`'s result (the outside API, tier 2 #3) and changes in IDN and both add-ons. Q4.
- **Time on the cable and in the DAC:** not measurable from the host without hardware; the latency-bench harness models it on loopback. The queued time (Q2) is the host's own estimate.
- **Per projector instead of per driver:** the rings are per projector, so a later tooltip line per laser is cheap; the view has no projector names (it draws from the snapshot, not app state), so not now.
- **Per-engine stats into app state** through the status poll (`output_runtime.clj:240`): writes app state at the poll's rate for a dev display; the snapshot path already exists.
- **JFR's unused `IdnStreamingEvent` and `EffectChainEvent`** (04 #13): left to QW5.
- **Replace or refactor:** replace the profiler's two rings and `get-recent-stats` (narrow seam: callers listed in §4; pins: the frame-profiler tests and `show_clock_test` pass on the old code first). Refactor the engine and the views in place.
- **Sender pool** (branch `sender-pool/plan`) moves `send-provided!` into turn fns; whichever lands second carries the record call over (one line).

## 10. Lanes and merge order

One lane: P1 and P2 share `:frame-stats`'s shape; ~10 files.

| Phase | Branch | Owns | Focused tests |
|---|---|---|---|
| P1 measure | `latency-display/p1` | `profiling/`, `streaming_engine.clj`, `show_clock.clj`, `output/driver.clj` | latency-test, frame-profiler-test, streaming-engine-test, show-clock-test, the walk at default seeds |
| P2 show | `latency-display/p2` | `status_bar.clj`, `preview.clj`, `docs/PROFILING.md` | status-bar-test, preview-test, streaming-status-test |

Before the land: `OUTPUT_WALK_SEEDS=200` walk, `clj -M:tlc .agents/skills/verify-safety-stage` (Q5), the scorecard, the full suites.

## 11. Questions for the owner

- **Q1. What "total" counts.** A frame waits after the tick renders it before its engine takes it: about 0.2 ms for IDN, up to a tick (16.7 ms) for FB3, FB4 and ILW, which take the newest tick when the device's queue needs points.
  - ★ **A. Work only:** render + frame + send; the wait in the tooltip. It's what you described, and it moves when the code gets slower, not when the pull phase drifts.
  - B. Age: tick start → sent, wait included. Closer to what the light sees, but noisy on buffered drivers.
  - C. Both, side by side: twice as wide.
  - Blocks P2.
- **Q2. A buffered driver's device queue.** FB3, FB4 and ILW keep ~30 ms of points queued (the projector's Lead), most of their real delay; IDN has none.
  - ★ **A. "+29 ms queued" after the total** in the bar: the number nobody would guess.
  - B. Tooltip only.
  - C. Not shown.
  - Blocks P1 (whether `:queued-us` is recorded) and P2.
- **Q3. The preview header** (dev mode, "µs/frame", the render only today).
  - ★ **A. The slowest output's total:** "3.6 ms/frame · FB3", or the render when nothing streams.
  - B. Keep the render.
  - C. Remove it: the status bar has it all.
  - Blocks P2.
- **Q4. Packet build and the write as two numbers.**
  - ★ **A. No:** the host times `:send-frame!` as one; no driver API change, add-ons untouched.
  - B. Yes: an optional `:encoded-ns` in `:send-frame!`'s result; IDN, FB3, FB4 and ILW set it, and the tooltip splits send into build + write. Costs a contract change and two add-on releases.
  - Blocks P1.
- **Q5. The safety-stage gate.** P1 edits `send-provided!`, which holds the sanitize call; the call, its arguments and its order don't change, only the timing around it.
  - ★ **A. Run `verify-safety-stage` with TLC, the existing safety tests and the scorecard;** no `Safety-reviewed:` trailer, since nothing on the light's path changes.
  - B. The full gate: TLC, several reviewers by lens, a timing probe on a quiet machine, and the trailer.
  - Blocks the land.
- **Q6. Who sees it.** Answered **B** (owner): every user.
  - A. Dev mode only, as now.
  - B. Always.

All answered (2026-12-22).

## 12. As built

- **Render** times the tick from its first line to the `:at-ns` stamp. The stats (`stats-step`) moved after `publish!`, so neither Render nor any frame waits for the profiler; the published snapshot carries the stats computed one tick earlier (`show_clock_test/snapshot-carries-the-beat-and-the-stats-test`).
- `recent-stats` reads only the window's sends and at most 120 ticks (`lookup-ticks`), and reads past a stale head slot (`frame_profiler_test/recent-stats-reads-past-a-stale-head-test`). `summarize` sums each driver's sends into arrays.
- Status-bar label is **Latency** (not "Outputs", which sat beside "Output"). `latency/ms-text` is the one µs → "1.2" formatter (status bar and preview).
- Also changed: `ui-test.preview-test/preview-timers-stop-with-their-cells-test` counts the header's frame-time timer, now always on.

**Cost** (the owner's question). Allocation, the scorecard with escape analysis off, macOS arm64: every tick metric fell about 7.5 KB a tick against a run of `f48d2485` the same day (`tick` 447,174 → 439,607; `tick-ilda` 46,283 → 38,846); baselines lowered in 22496901. Time, a probe (`~/bench/latency-display/`, outside the repo) of old against new, Apple M1, load 1.5-2.5, "no other busy JVM", the app's JVM flags, median of 7, two runs each:

| Runs | Old | New |
|---|---|---|
| per send, on the streaming thread | 125 ns, 128 B (4 `nanoTime` + `record-idn-streaming!`) | 103 ns, 96 B (5 `nanoTime` + `record-send!`) |
| per tick, on the clock thread | 138 ns, 637 B (`record-frame-timing!`) | 59-72 ns, 72 B (`record-tick!`) |
| per 250 ms, on the clock thread | 27-32 µs, 205 KB (`get-recent-stats 60`), before publish | 68-69 µs, 71-77 KB (`recent-stats`, 4 lasers × 60 sends/s), after publish |
| same, worst case | | 0.75-0.77 ms, 0.74-0.80 MB (4 lasers × 1000 sends/s, a pull driver's ceiling) |

Against a 16.7 ms frame the monitoring costs about 0.1 µs a send and a tick, and 0.07 ms every 250 ms off the frame's path: less garbage than before, and nothing new before a frame goes out.
