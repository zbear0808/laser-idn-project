# 03: the tick's fixed costs (everything in `show-clock/tick!` but rendering items and effects)

Reviewer lane 03, read-only, at `48f07a97` (the worktree's `src/` is unchanged from it). Nothing was timed. *Ran* means I counted samples in the brief's collapsed profiles (`debug-output/verify/cpu-collapsed.txt`, `alloc-collapsed.txt`) with small Python scripts in `~/scratch-tick-review/lane03/`. *Read* means I read the code. Every ms figure is a profile share × the stage probe's 8.20 ms tick median, so each one is *unverified*.

## 1. Summary

The tick's fixed costs are small. Of the tick's CPU samples (16,981, 24.3% of all), `show_clock$render` takes 16,321 (96.1%). Everything else in `tick!` is 660 samples (3.9%, about **0.32 ms** of 8.20 ms at 200 lasers). 195 of those are one unexplained frame (F7), so the code in this lane that I can attribute is about 2.7% (**0.22 ms**). Of the tick's allocation, render is 99.58%, and this lane is 0.42%. Nothing in this lane is worth cutting for GC.

I found about **0.1–0.15 ms a tick** to cut. The largest piece is `timeline-cue?`, which scans every item of a grid cue about 7 times a tick (F1, ~1.0% of the tick). Two things matter more than that, though neither is a cut in this lane:
- **The p95.** The last review blamed the tick's p95 on `cue-warnings`, which is now fixed, yet the p95 is still 14.2 ms. It is most likely GC pauses off the tick thread (F2).
- **GC.** The cut that matters is in render's point allocation, about 25–31 MB a tick (§3 GC).

How it scales with lasers: almost nothing in this lane grows with the laser count. `laser-frames` is O(L), and `cue-warnings` is O(cues × L) on one tick in 15. At 1 or 20 lasers the fixed part is about 0.1–0.2 ms. In this scenario the cue has one item per laser, so F1 also grows with lasers, but in general it grows with the items in the grid.

## 2. The last review's findings in this lane

- 01 R2 / 02 F2 (`cue-warnings` was the p95, about 6–8 ms on one tick in 15): **fixed** (`36d03dce`, `edc7d171`). `compose/cue-warnings` is now 17 samples (0.1% of the tick), roughly 0.1–0.2 ms on a stats tick. The p95 did not move (14.2 ms before and after), so the claim that it *caused* the p95 was **wrong**, or only half right (F2).
- 01 R8 / 02 F3 (the preview's `:points` copies 100 k points on the FX thread; the `=` on the drawn vectors): **open** (F3).
- 01's "not findings":
  - `record-render!`/JFR cheap: **right**, though it is 0.34% of the tick (F4).
  - `engine-inputs` cheap: **right**, 0.05%.
  - `laser-frames` cheap: **right**, 0.28%.
  - `routing-step` cached: **right**, 0.11%.
- 03 #1 (200 engines wake through one monitor, plus the 5 ms rechecks): **open**. `publish!`'s `notifyAll` (`show_time.clj:615-624`) and `await-tick` (`:703-718`) are unchanged. That is the engines lane's.

## 3. Findings

### Where the tick's non-render CPU goes (Ran)

Children of `show_clock$tick_BANG_` in the CPU profile, as a share of the tick's samples:

| Part | Samples | % of tick | ≈ ms at 200 |
|---|---|---|---|
| render (lanes 01/02) | 16,321 | 96.1 | 7.88 |
| `show-time/step` | 214 | 1.26 | 0.10 |
| `APersistentVector.valAt` directly under `tick!` (F7) | 195 | 1.15 | 0.09 |
| `laser-frames` (200 delays) | 47 | 0.28 | 0.023 |
| `status-step` (incl. `cue-warnings` 17) | 33 | 0.19 | 0.016 |
| `active-runs` | 24 | 0.14 | 0.011 |
| `routing-step` | 18 | 0.11 | 0.009 |
| `stats-step` (`frame-stats`) | 16 | 0.09 | 0.008 |
| `timecode-hub/resolve-position` | 11 | 0.06 | 0.005 |
| `me/engine-inputs` | 9 | 0.05 | 0.004 |
| `vibe-step`, `pulse-view`, `positions`, `chase-sources`, `publish!`, `live-state`, `faders/tick-inputs` | ≤8 each | ≤0.05 | — |

Inside render but in this lane: `record-render!` 57 samples (0.34%), of which the point-count `transduce` is 50; `render-context-with-inputs` 5; `edited-cells` 4.

In the allocation profile, render is 57,369 of the tick's 57,613 samples (99.58%). Then come `show-time/step` 0.15%, `laser-frames` 0.14%, `active-runs` 0.03%, and `status-step` 0.03%.

### F1. `cue-chains/timeline-cue?` scans every item of a grid cue, about 7 times a tick. Med (Low gain, S effort, no risk)

- **Where:**
  - `animation/cue_chains.clj:28-43`, the `some` over `:items` with 3 `contains?` each, taken whenever `:editor-type` is absent. Only shows ever get `:editor-type` (`events/handlers/shows.clj:73`, `timeline/model.clj:561`), so every grid cue takes the scan.
  - It is reached through `playback/chases?` (`timeline/playback.clj:75`, from `show_time.clj:145` `chased?` in `reconcile-runs` (`:189`), `:561` `active-runs`, `:329` `chase-reports`).
  - Also through `shows/follows-mtc?` and `follows-djlink?` (`timeline/shows.clj:103-110`, from `playable-shows` for **every grid cue and show each tick**).
  - Also through `playback/cue-bpm` (`playback.clj:19`, from `show_time.clj:225` `advance-run` and `frame_service.clj:302` `cue-render`), and `frame_service.clj:405`.
- **Cost (Ran):** 180 samples in all, 1.06% of the tick, about 0.087 ms a tick at 200 items, plus 0.2% of the tick's bytes (ChunkedSeq). By caller:
  - `chased?` 71
  - `cue-bpm` (advance) 23
  - `follows-djlink?` 20
  - `cue-bpm` (cue-render) 18
  - `active-runs` 14
  - `chase-reports` 12
  - `follows-mtc?` 11
  - `render-frames` 9

  It grows with the items in the grid, not with lasers: in a real show, `playable-shows` scans every cue's items twice a tick, whether or not it plays.
- **Fix (pure, same answers):** test the cheap key first.
  - `chases?`, `chases-mtc?`, `chases-djlink?`, `follows-*`: `(and (contains? #{:mtc :djlink} (:timeline/chase cue)) (timeline-cue? cue))`.
  - `cue-bpm`: `(or (when-some [t (:timeline/tempo-bpm cue)] (when (timeline-cue? cue) (cue-timing/tempo t))) global-bpm)`. `tempo` of nil is nil, so the result is equal.

  That removes 171 of the 180 samples. Better, given that no backward compatibility is needed: make `:editor-type` part of every cue where cues are made, and delete the item heuristic, so `timeline-cue?` is a `case`.
- **Risk:** none for the reordering, since `and` of two pure booleans gives the same result in either order. The data change touches the cue constructors and the reader.

### F2. The tick's p95 (14.2 ms against an 8.2 ms median) is not on the tick thread's CPU. Most likely GC pauses. High (as a diagnosis)

- **Evidence (Ran):**
  - After the `cue-warnings` fix, the stats tick does `stats-step` (16 samples) plus `cue-warnings` (17 samples): about 0.55 samples per stats tick over 60 stats ticks, around 0.1–0.2 ms. Every other part of the tick is flat per tick.
  - The p95 to p99 to max of 14.2, 14.7 and 15.9 ms is a plateau holding about 5–7% of the ticks, about 6 ms over the median, which nothing periodic in `tick!`'s CPU explains.
  - A CPU profile counts only time on the CPU, and a stop-the-world GC pause shows on the GC workers, not the tick thread. GC frames (`G1*`) are 2.1% of all samples, about 1,457.
  - The tick allocates about 25–31 MB (see GC below).
- **Why it matters:** a pause stalls the show clock and every engine alike, so it reaches tick-to-send and the live p95 of 17–29 ms. No cut in this lane moves it. Cutting render's allocation does.
- **Probe:** run the stage probe with `-Xlog:gc*:file=…`, and tag each `tick!` lap with `GarbageCollectorMXBean.getCollectionCount` before and after (a count), and with `(mod i 15)`. If the slow laps are the laps with a GC, this is confirmed. This needs the lone agent.

### F3. The preview's delay does all its work for every pane on the FX thread. Med, outside the clock thread, only with the preview open (open from 01 R8 / 02 F3)

- **Where:** `services/frame_service.clj:488-502` (`preview-data`), forced at `views/components/preview.clj:131`. `empty-message` reads `(seq (:points preview))` (`:133`), so even a pane aimed at one laser forces `:points` (`concatenate-frames` of every cue's zones: 100.2 k `conj!`s plus 398 blanks at 200 lasers) and `:ref-frames`. `:136` compares `drawn` (which holds the point vector) with `not=`, which walks every point when the content is equal but the objects are new.
- **Cost:** 1–2 ms of FX CPU a tick (01's estimate, *unverified*), plus a vector tree of 100 k slots (about 0.45 MB) a tick.
- **Fix:**
  - Make `:points` and `:ref-frames` separate delays, and have `:playing?` read `(seq cues)`.
  - Key `drawn` by `(:tick snapshot)` and the pane's target, not by the points.
  - Have a pane aimed at a laser read only `:projector-frames`.
- **Risk:** low. It is a views and `frame-service` change. Test it with the preview's TestFX tests.

### F4. `record-render!` counts every point and boxes a JFR array every tick, with JFR off. Low

- **Where:** `services/show_clock.clj:68-74`. The `:point-count` `transduce` over every cue's `vals :zone-frames` runs before `jfr/emit-frame-event!` (`profiling/jfr_profiler.clj:18`) checks whether the event class exists. `frame-profiler/record-frame-timing!` also swaps a `PersistentQueue` with a new sample map each tick.
- **Cost (Ran):** 57 samples, 0.34% of the tick, about 28 µs at 200 lasers. It grows with cues × zones.
- **Fix:** pass the count as a thunk, or check `@frame-event-method` first, so it is counted only when JFR records.

### F5. `cue-warnings` fans every cue out again, though the tick already did. Low

- **Where:** `routing/compose.clj:283-311` calls `fan-out` for each cue. `frame_service.clj:478-486` `laser-frames` already holds the same fan-out in its `pictures` delay, which the engines force.
- **Cost (Ran):** 17 samples, about 0.1–0.2 ms on one tick in 15. It grows with cues × keys + cues × lasers.
- **Fix:** return the `pictures` delay with `:composed` (for example, under `:pictures` in the snapshot), and have `cue-warnings` take it.
- **Risk:** the warnings must stay `=`. `compose`'s tests cover that.

### F6. `laser-frames` rebuilds a map of 200 delays and closures every tick. Low

- **Where:** `frame_service.clj:478-486`.
- **Cost (Ran):** 0.28% of the tick and 0.14% of its bytes, about 23 µs at 200 lasers. It is O(L), and the only per-laser fixed cost on the clock thread.
- **Fix:** none worth doing alone. If lane 02 moves composition onto the clock thread or into a shared pass, fold it in there.

### F7. 195 samples of `APersistentVector.valAt` hang directly off `tick!` with no caller. Low (accounting)

- **Where:** the stack `show_clock$tick_BANG_.invokeStatic;APersistentVector.valAt;…;Util.isInteger`. `tick!` itself reads no vector by key. This is almost certainly render's per-point `get`, attributed to the wrong frame by inlined code. Counted as render, it would make render 97.2%.
- **Probe:** profile again with `-XX:+DebugNonSafepoints` (async-profiler's `--cstack`/`jfrsync`).

### F8. What the snapshot keeps alive at each young GC. Low (it matters only with GC)

- **Where:** `show_time.clj:615` `!snapshot` holds `:cues` (every rendered zone frame: about 100 k rotated points, roughly 11–13 MB), `:composed`'s delays (which capture `cues` and `pictures`), and `:preview`.
  - `views/components/clock_view.clj:132-140` (`every-pulse?`, used only by the timeline editor's playhead) keeps the *previous* snapshot in `prev`.
  - `preview.clj:136` keeps the last drawn point vector.

  A young GC during tick n+1's render therefore copies tick n's frames, plus tick n−1's while the timeline editor is open.
- **Fix:**
  - `clock_view` should keep only the fields its painters read from `prev` (`:tick`, `:positions`, `:at-ns`), not the whole snapshot.
  - The real lever is fewer objects per point (GC below).

### Checked and cheap (Ran or Read)

Each is O(1) in lasers and ≤0.1% of the tick:
- `faders/tick-inputs` (`vibes/faders.clj:32`)
- `timecode-hub/resolve-position` (`input/timecode_hub.clj:57`)
- `live-edits/tick-state` (`events/live_edits.clj:96`, memoized on state identity)
- `rig/cached-routing` (`routing/rig.clj:473`, identity on 5 slices)
- `me/engine-inputs` (`backend/multi_engine.clj:44`, lookups)
- `status-step`'s `app-status` and `mirror-status`
- `vibe-step`
- `publish!` on the clock side
- `output-errors/ok!`
- `index-replays` (rebuilds only when a cue isn't `identical?`)

`show-time/step` without F1 is about 77 samples (0.45%). `dispatch!` is a no-op in the probe. Live, the status goes out at most every 250 ms and only when it changed.

### GC: what would cut the allocation rate most (Ran, on the alloc profile, all of it render, lanes 01/02)

The point code makes 97% of the tick's bytes, and the tick makes 91% of all bytes:

| Site | Share of the tick's bytes |
|---|---|
| `generate_circle` (Double, Object[], PersistentVector) | 38.4% |
| `types/unit-box` (boxed colours) | 14.2% |
| `types/update-point-xy` (rotation's new point) | 38.1% |
| `into-points` + `map-points` | 3.2% |

A generated point is about 144 B (the vector 40 B, its `Object[5]` 40 B, and 4 Doubles: x, y and the two colours that aren't 0 or 1). A rotated point is about 112–130 B. At 100.2 k points, that is roughly 25–31 MB a tick, or 1.5–1.9 GB/s at 60 Hz (*unverified*: object sizes × points, consistent with the profile's even split between generating and rotating).

In order of bytes cut:
1. **Keep the frame of an untimed generator (01 R1, lane 01's).** It removes generation and colour boxing: about 52% of the tick's bytes.
2. **Box r, g and b once per frame (01 R7).** About 14%, when the cache misses or the preset is timed.
3. **Larger: a packed point representation.** One `double[]` (or `float[]`) per frame instead of 2 objects plus Doubles per point: about 80–90% of the bytes, and far fewer objects for G1 to copy (F8). It changes the effect and generator API, `types`, the drivers' point input (`docs/OUTPUT_DRIVERS.md` §2, the C-contract for frames handed to drivers), and the safety stage's reader. It needs the owner's decision and the full gate for the safety stage.

Nothing in this lane allocates more than 0.15% of the tick.

## 4. Proposed cuts

**Quick wins**
1. F1, reordering the `and`: `timeline/playback.clj:19,62,68,75` and `timeline/shows.clj:103-107`. S. No risk. Probe: the stage probe's tick median (expect about −0.08 ms at 200), plus a count of `timeline-cue?` calls a tick (a counter in a REPL with `with-redefs`, counted, not timed).
2. F4, counting points only when JFR records: `show_clock.clj:68-74` and `jfr_profiler.clj:13-25`. S. No risk. Probe: the scorecard's `tick!` bytes, or the stage probe.
3. F3's message fix: have `:playing?` read the cues, and key `drawn` by tick. `preview.clj:128-139`. S. Risk: preview tests. Probe: time `(deref (:preview (show-time/latest)))` on the stress snapshot, and the preview's TestFX tests.

**Medium refactors**
4. F3 in full: split `:points` and `:ref-frames` into their own delays, and have a laser pane read only `:projector-frames`. `frame_service.clj:488-502`, `preview.clj`. M.
5. F5: return the tick's `pictures` delay with `:composed`, and pass it to `cue-warnings`. `frame_service.clj:478`, `show_clock.clj:105-113,246-250`, `compose.clj:283`. S–M. Probe: the stage probe's tick max, and `=` warnings on the compose fixtures.
6. F1 in full: `:editor-type` on every cue, written where cues are made (no migration: old files don't need to load), with the heuristic deleted. M. It touches the cue constructors, the persistent reader and `clipboard.clj:115-135`.
7. F8: `clock_view` keeps a few fields of `prev`, not the snapshot. S.

**Larger efforts**
8. F2, the GC diagnosis first (the lone agent). Then lane 01's generator cache, then the packed point representation (owner decision; changes the generator and effect API, the driver frame input, and the safety stage's reader).

## 5. Order of work and dependencies

- 1, 2, 3 and 7 can be done now, in any order. Each is independent of the other lanes.
- F2's probe should come before anyone claims a p95 win. If it confirms GC, lane 01's R1 (the generator cache) is the p95 fix, and should be measured on p95 as well as the median.
- 5 waits on lane 02's shape for `:composed` and the pictures.
- 4 is the views' work, and can share a branch with 3.
- The packed representation depends on lanes 01, 02 and 04 (wire) and the safety stage together. Plan it as its own decision.

## Probes that would settle each claim

| Claim | Probe |
|---|---|
| F1 gain | Stage probe A/B, tick median at 200, and a call count of `timeline-cue?` a tick |
| F2 | The stage probe with `-Xlog:gc*` and laps tagged by GC-count delta and `(mod i 15)` |
| F3 | Time `(deref (:preview snapshot))` on the stress snapshot; FX-thread CPU in the live run with the preview open |
| F4, F5, F6 | The scorecard's `tick!` bytes per call; the stage probe's tick median and max |
| F7 | Profile again with `-XX:+DebugNonSafepoints` |
| GC estimate (25–31 MB a tick) | ThreadMXBean `getThreadAllocatedBytes` around one `tick!` on the stress state (a count) |

## Verification of the High findings (2026-12-19)

- **F2 (the p95 is GC): confirmed for G1, measured.** `:test-timing` sets no GC, so the stage probe runs G1 (256 MB start, 4 GB max). A counting reviewer saw 33 young GCs in 600 tick laps (5.5%), spread over tick numbers mod 15, not on the stats tick. The stage probe under `-Xlog:gc` logged about 240 young pauses of 5.8–6.0 ms each over the run: the p95 plateau is those pauses. The shipped app runs ZGC (`deps.edn` `:laser-show`, which `build.clj` ships), where there are no such pauses but the mutator pays more: see 00-overview § Measured after the reports. The cut is fewer bytes either way; the GC is an owner decision.
- Counted bytes: `tick!` at 200 lasers allocates 33.5 MB (median, 33.51–33.90), backing lane 07's 33 MB rather than this report's 25–31 MB.
