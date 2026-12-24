# The tick-cost review: where a 200-laser tick's time goes, and what to cut

**Status:** Review (2026-12-19)   **Last verified against:** 570aca3c

Seven read-only reviewers, one per part of the tick (brief: `plans/2026-12-19-tick-cost-review/brief-review.md@3feab830`), on the 200-laser stress scenario at master `48f07a97`, starting from the profiles in the brief and the last review ([`../2026-12-18-stress-200/00-overview.md`](../2026-12-18-stress-200/00-overview.md)). Fresh reviewers checked every High finding against the code; their verdicts close each area file. The GC and live numbers in § Measured were run after the reports by the one agent alone on the machine; every other gain is *unverified* arithmetic on the profiles.

**Deleted once finished (2026-12-24):** `brief-review.md`. Read one with `git show 3feab830:plans/2026-12-19-tick-cost-review/<file>`.

## Start here

The owner approved every ★ (2026-12-19). Phases 1–3a landed from `tick-cost/integration`:
- D1: the app ships G1 with compact object headers.
- 01 F1 F5, 02 F1 F2 F3, 03 F1 F4 F5, 04 P1–P4, 05 F1 F3 F4 (the safety stage, through its full gate) and 06 F1 F2 F5.
- D3's `:reads-time?` flag.

Measured alone on an M1 against `06ef2524`, at 200 lasers:

| Stage probe | Before | After |
|---|---|---|
| All of it, one tick | 24.3–24.6 ms | 7.7–8.0 ms |
| Show clock tick | 8.5–8.6 ms | 3.6–3.7 ms |
| Sanitize | 3.7–3.8 ms | 1.3 ms |
| Packet | 11.3–11.5 ms | 2.1 ms |

Live, the process went from 3.4 to 1.3–1.6 cores, and tick to send from 6.3 to 2.2–2.4 ms. The scorecard's 10-laser stress tick went from 1.70 to 0.77 MB.

Phase 3b landed too (2026-12-21), as the packed-frame plan's six phases (`2c67805b`, `fc89ce84`, `2929d1fc`, and P6 after them). A frame is a packed `Frame` end to end, effects are point kernels and frame-ops with identity shortcuts on every chain (calibration too), and static item chains are remembered across ticks. At 200 lasers, alone on an M1, the stage probe's whole tick is about 3.2 ms (from 23.2 ms before this review), the show clock's tick about 1.1 ms (from 8.2 ms), sanitize 0.17 ms (from 3.7 ms) and packet 1.39 ms (from 10.8 ms). FV1 (the dark tail, found while gating) landed in `1c08ad19`, narrowed to a 2 ms margin before the stop's deadline.

Left open:
- 05 F3(b): normalize a real zone once a frame. Today only the default zone skips the rebuild; doing it for every zone needs a trusted-zone apply step.
- The 2 ms FV1 window (verify-output-lifecycle `DarkAfterLateFrame`), and FV4's mutual exclusion of the tail's send and `close!`.
- 06 F3 (D5): virtual threads. Re-measure first.
- 06 F4: the parallel wake.
- 04 P5: the cost of the UDP send itself.
- A dev-only issue: reloading `idn/stream.clj` in the REPL breaks an open session's `Encoder` hint until the laser reopens.

## Measured after the reports (Apple M1, 8 cores, alone, master `48f07a97`)

Stage probe at 200 lasers, medians (p95, p99) in ms; each line one fresh JVM:

| JVM flags | tick | sanitize | packet | all of it | GC |
|---|---|---|---|---|---|
| `:test-timing` as is (G1, 256 MB–4 GB) | 8.18 (14.16, 14.57) | 3.65 | 10.80 | 23.23 (29.24) | 248 young pauses, median 5.4 ms |
| G1 + `-XX:+UseCompactObjectHeaders` | 8.11 (13.51, 13.92) | 3.76 | 11.25 | 23.75 (29.24) | 217 young pauses |
| the app's: ZGC, `NewRatio=1`, `CompileThresholdScaling=0.1` | 9.81 (17.09, 20.88) | 4.06 | 13.15 | 28.06 (38.63) | concurrent |
| the app's, again | 9.36 (14.85, 19.92) | 5.42 | 13.16 | 28.98 (37.52) | concurrent |
| the app's + compact headers | 9.61 (12.83, 15.85) | 4.11 | 12.47 | 27.16 (31.80) | concurrent |

Live, `live-200-lasers-test` (200 engines, the show clock, one loopback sink, 10 s):

| GC | ticks a second | tick median (p95, p99) | tick to send | process CPU (engines, clock, JVM) |
|---|---|---|---|---|
| G1, run 1 | 60.1 | 8.94 (14.29, 17.14) | 3.19 ms | 3.47 cores (2.61, 0.54, 0.24) |
| G1, run 2 | 60.1 | 9.07 (16.81, 18.04) | 3.11 ms | 3.49 cores (2.61, 0.54, 0.26) |
| the app's ZGC, run 1 | **57.2** | 11.64 (21.55, 24.98) | 4.33 ms | 3.46 cores (2.50, 0.66, 0.24) |
| the app's ZGC, run 2 | **50.7** | 14.92 (25.26, 33.07) | 5.05 ms | 3.22 cores (2.29, 0.66, 0.22) |

What this settles:
- **The p95 is G1's young pauses** (03 F2, 01 F6): about 6 ms each, one every ~18 ticks, from 33.5 MB allocated a tick. Fewer bytes is the fix under any collector.
- **The live baseline is 2.6 engine cores now, not 3.3** (06 F0): the routing index took the rest.
- **The shipped GC costs the most of anything measured here.** Under ZGC every stage is 15–25% slower on the mutator side, and live the show clock falls to 51–57 ticks a second at 200 lasers. `build.clj:75` ships `:laser-show`'s `:jvm-opts`, so this is what users run. Not measured: a small rig, where both collectors may be fine (D1).

## Area reports

| # | Area | Findings | High: confirmed / overstated / refuted | Top cut |
|---|---|---|---|---|
| 01 | [render and generators](01-render-generators.md) | 7 | 2 / 1 / 0 (F1's design must change; F3 has no gain here) | preset memo, ~4.1 ms |
| 02 | [effects and modulation](02-effects-modulation.md) | 8 | 1 / 1 / 0 (F5 is Medium) | trig hoist, ~0.85 ms |
| 03 | [tick fixed costs](03-tick-fixed-costs.md) | 8 | 1 / 0 / 0 | little here: 0.3 ms outside render |
| 04 | [IDN packet](04-idn-packet.md) | 8 | 0 / 1 / 0 | writers per layout, ~7–8 ms |
| 05 | [safety and sanitize](05-safety-sanitize.md) | 8 | 0 / 3 / 0 (F4 is the safety stage too) | `good-point?` fast path, ~2–2.7 ms |
| 06 | [engine threads](06-engine-threads.md) | 7 | 3 / 1 / 0 | `record-outcome!` and the 5 ms re-check, ~0.3 cores |
| 07 | [frame representation](07-frame-representation.md) | 7 | 1 / 2 / 0 | identity effects return the frame; the packed frame later |

No High finding was refuted. Six were overstated; the area files carry the corrected gains. Two verdicts change a design:
- **01 F1** as written moves light. `compose/merge-pictures` and `tagged-apart?` treat `identical?` frames as one picture, so a value-keyed memo that hands two equal items one frame object would merge two halves into one whole picture. Key per (cell, item), or copy on a second hit in a tick.
- **05 F2**'s shared `finite-point?` would change which points light. The sanitizer keeps points the zone drops, so only a shared `PersistentVector` branch may be factored out.

## Cross-cutting themes

1. **Generic reads on boxed points** (04 P1, 05 F1, F2, 07 F3). Each reader re-dispatches per value: `RT.get`, `Util.equiv`, `Numbers.category`, `finite`. One fix serves all of them: type-guarded `PersistentVector` reads with `.nth` and a `Double` check, then the old path for anything else. The writers in 04 P1 are one instance, sanitize's in 05 F1 another.
2. **Allocation drives the tail** (01 F1, 02 F5, 03 F2, 07 F1). The tick allocates 33.5 MB; the circle is 55%, rotation's new points 38%. The preset memo removes about half of it. Fused kernels or a packed frame would remove most of the rest. Compact object headers cut a point from 184 to 141 B with no code change.
3. **Same frame object, same picture** (01 F1, F3; 07 F6). Any cache across ticks must keep compose's identity rule: one frame object per (cue, item) slot in a tick.
4. **Per-frame shared counters and atoms on 200 threads** (04 P4, 05 F5, 06 F1, F5). Do no work when logging is off, use per-session counters, and test identity rather than hashing.
5. **The safety stage on the hot path** (05 F1–F4, 07 F3, 02 F5's calibration path). Each cut there needs the owner's yes, `clj -M:tlc .agents/skills/verify-safety-stage`, several reviewers, the scorecard and a quiet timing probe.

## Ranked priorities

**Phase 0: probes and pins first.**
- A golden of exact IDN bytes for edge values in every layout (04 P1's gap; the scratch encoder probe is the template). [04]
- Scorecard cases for each cut below:
  - `generate-frames-by-zone` of the stress cue [01, 02];
  - a 3-effect chain over 501 points [02];
  - `apply-effect-chain` at identity params [02, 07];
  - sanitize of the stress frame [05].
- A stage-probe variant with `:limits` on every laser, so the zoned path has a before. [05]
- A compose test: two equal items on `:auto/left` and `:auto/right`, the same with and without a memo. [01]
- A ZGC-versus-G1 run on a small rig: 4 lasers, 20 items, a few effects. [D1]

**Phase 1: quick cuts, no owner decision.**
1. **04 P1:** one point writer per layout, chosen at `open`, byte-identical (about 7–8 ms of engine CPU, 0.4–0.5 cores live). Do it with **04 P3** (an encoder built at open) and **P4** (no shared counter).
2. **02 F1 / 01 F2:** rotation's trig once a frame (about 0.85 ms of the tick).
3. **06 F1:** `record-outcome!` tests by `identical?` (0.1–0.17 cores here).
4. **03 F1:** `timeline-cue?` checks its cheap key first (about 0.09 ms); **03 F4:** `record-render!` only while JFR records.
5. **07 Q1 / 02 F6:** effects at a no-op value and an all-identity chain return the frame as is. This is 0 here, but every real rig's default calibration chain is all identity. The calibration path is inside `projector-frame`, so that half is phase 3.

**Phase 2: structural, owner decisions noted.**
1. **01 F1:** the preset memo, keyed per (cell, item, preset, params), two generations, kept in the show clock's runtime (about 4.1 ms and 18.7 MB a tick; it should halve the GC pauses). [01, 03]
2. **06 F2:** wake the engines on stop, then drop the 5 ms re-check (0.12–0.22 cores; TLC rerun, walk step). [06]
3. **02 F2, F3:** one modulator context per timing context, and a per-instance effect setup cache (about 0.3 ms). [02]
4. **04 P2:** send without copying the packet twice (about 98 MB/s less garbage). [04]
5. **03 F3:** the preview's delay split per pane (UI thread, preview open only). [03]
6. **01 F3:** the static effect chain cache (needs D3). [01]

**Phase 3: safety stage (needs D2) and representation (needs D4).**
1. **05 F1:** `good-point?`'s `PersistentVector` fast path (sanitize 3.66 → 1.0–1.6 ms).
2. **05 F2:** the same in `safety/finite-point?`, behind the type guard only (zoned rigs).
3. **05 F3:** normalize once.
4. **05 F4:** `report-skips!` reads the error map once.
5. **02 F5 / 07 M1–M2:** frame accessors, then fused point kernels, signed so that a packed frame needs no second port.
6. **07 L1:** the packed `double[]` frame end to end (about 4 ms more off the tick and 1–1.5 ms off the engines beyond the above; 33 → about 8 MB a tick).
7. **06 F3:** virtual threads for the built-in IDN engines (needs D5).

## Dependency notes

- **04 P1 and 07 M1 both rewrite `write-point!`:** one lane, P1 first.
- **02 F5 and 07 M2 are one design:** one owner, and the kernel signature works on vectors and packed arrays alike.
- **The preset memo (01 F1) comes before 01 F3 and 07 L1-B:** the memo's frames must stay immutable, so an in-place runner copies first.
- **05 F1 lands before 07 L1-C:** it becomes the non-packed path.
- **06 F2 and 06 F3 both change the streaming engine:** each is a `verify-output-lifecycle` TLC run and a walk-test step, and the integrator's 200-seed `output-runtime-walk-test` sweep.
- **Every timing claim above waits for its A/B on the one agent alone on the machine**, and the scorecard baselines move in the commits that claim them.

## Decisions for the owner

- **D1. Which garbage collector the app ships with.** The shipped app runs ZGC (`deps.edn` `:laser-show`, packaged by `build.clj`). At 200 lasers, ZGC made every stage 15–25% slower, and live the show clock dropped to 51–57 ticks a second. G1 held 60 with roughly 6 ms pauses about three times a second. Options:
  - (a) Switch to G1 now. This is one line, but it adds the 6 ms pauses until the memo cuts bytes.
  - (b) ★ Measure a small rig first (Phase 0's run), then switch to G1 if it's no worse there. Add `-XX:+UseCompactObjectHeaders` either way. This is the cheapest way to choose on evidence, since a small rig is what most shows are.
  - (c) Keep ZGC and rely on cutting allocation.

  Blocks: nothing in Phase 1. It decides how much Phase 2's memo is worth to the p95.
- **D2. The safety-stage cuts** (05 F1–F4, the calibration half of 07 Q1). Each must leave every point's light and place the same, which a 500-case equivalence probe already shows for F1. Options:
  - (a) ★ Approve 05 F1, F3 and F4 as one safety phase with the full gate. It is about 2–2.7 ms of engine CPU, and the equivalence is already shown.
  - (b) Approve F1 only.
  - (c) None for now.

  Blocks: Phase 3 items 1–4.
- **D3. A rule for effects: one that reads time outside its params, or is random, declares it** (`:reads-time?`). Only trace-fade does today. Options:
  - (a) ★ Add the flag, and add-on effects default to "reads time". This unlocks caching static chains in real shows.
  - (b) No flag, and no chain cache.

  Blocks: 01 F3, 02 L1.
- **D4. How far to change the frame's shape** (a frame is a vector of `[x y r g b]` vectors today). Options:
  - (a) The quick wins and the other lanes' cuts only.
  - (b) Packed on the engine side only.
  - (c) ★ Packed end to end, staged: accessors, then kernels, then the packed frame. The first two pay alone, and effects aren't an add-on surface, so `:apply-transducer` can be replaced outright.

  Blocks: Phase 3 items 5–6.
- **D5. Virtual threads for the built-in IDN engines** (add-on drivers stay on OS threads). This is 0.3–0.6 cores, unverified. It needs hosts resolved when a laser opens, or IP addresses only, and the stress test's per-thread CPU would need reworking. Options:
  - (a) Do it after Phase 1–2, measured.
  - (b) ★ Not yet: re-measure after Phases 1–2, when the engines' share is smaller.

  Blocks: nothing.

Reply all ★, or name the ids you'd change.

## Since the last review (`plans/2026-12-18-stress-200/`)

- **Fixed:** the routing fan-out (02 F1, F2, F4; 01 R2), landed in `673433cb`.
- **Still open:** the preset regeneration (01 R1, now designed, with the identity condition), rotation's trig (01 R3, smaller than estimated), the per-item chain rebuild (01 R4), wire W1–W6, the engines' re-check and wake, and `report-skips!`.
- **Wrong:**
  - cue-warnings as the cause of the p95 (it is G1's pauses).
  - The engines' monitor spinning as a big cost (about 2%).
  - 12.8 MB of cold packet buffers (about 700 KB are touched).
  - The last review's `Indexed` fast path for W4 (an `ArrayChunk` would light points dropped today).
  - "A packed frame changes the driver contract" (C-1 already makes a frame opaque).
