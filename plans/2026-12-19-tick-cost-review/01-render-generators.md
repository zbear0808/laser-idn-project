# Lane 01: the show clock's render of items (render, generators, the preset registry)

Reviewer report, read-only. Worktree `tick-cost-review`, branch `tick-cost-review/review` at `63e68d69`; `src/` is identical to `48f07a97` (`git diff --stat 48f07a97 HEAD -- src` is empty), so every line number holds at `48f07a97`. Nothing was timed. One counting probe was run (`~/scratch-tick-review/count.clj`, `clj -M:mac-arm:dev -i`: bytes a call by `ThreadMXBean/getThreadAllocatedBytes`, escape analysis on, so a lower bound). The CPU and allocation shares are from the brief's collapsed stacks, re-cut with `~/scratch-tick-review/agg.py` and `self.py`.

## 1. Summary

The show clock's render is the tick: `render` is 96% of `tick!`'s samples and 99.6% of its allocation, and the 200 items' per-point work is nearly all of that. The circle generator is 56% of the tick's samples (about 4.1 ms of 8.2 ms) and 54.5% of its allocation (93 KB an item, 18.7 MB a tick, *Ran*). The rotation is about 3.1 ms, once you add back its `cos` and `sin`, which the profiler lost to `[unknown_Java]`. The circle is rebuilt every tick, though its params map is the same object on every tick. A two-generation preset-frame memo, keyed by the params' value, removes the generator from the tick at almost no cost per hit. A constant-angle hoist in `rotation-xf` removes about 0.8 ms more. Together they take about 4.9 ms of 8.2 (60%) and 56% of the tick's garbage. A static-chain memo does nothing in this scenario, but in a real show it makes most items' frames free and identical across ticks. That identity is what lets the engine lanes skip sanitize and packet work for frames that didn't change.

How the tick's 8.2 ms splits (samples per ms ≈ (16,981 tick + 1,959 lost trig) / 8.2 ≈ 2,310):

| Part | Samples | ≈ ms | Note |
|---|---|---|---|
| `generate-circle` (incl. `into-points`) | 9,478 | 4.1 | trig 19%; transient `conj!`/`ensureEditable`/`AtomicReference.get` ≈ 31%; point fn and boxing ≈ 38% |
| effect chain, point work | ≈5,300 + 1,959 trig | 3.1 | `update-point-xy` 1,230 samples (0.53 ms); transient conj ≈ 28% |
| per-item setup (`make-effect-transducer`, `frame-context`, merges, filterv) | ≈1,000 | 0.4 | about 2 µs an item |
| the rest of `tick!` (`show-time/step` 1.3%, `map-frames-once` 1.0%, `merge-key-frames` 0.6%, `laser-frames` 0.3%, status, routing) | ≈600 | 0.3 | |

**The lost trig:** 1,959 samples are `[unknown_Java];dcos` and `[unknown_Java];dsin`, with no Java frames above them. That is 2.8% of all samples, nearly the same as the circle's 1,808 trig samples. The rotation makes exactly as many `cos` and `sin` calls as the circle (200 × 501 each), so these samples are almost surely the rotation's. The tick's real CPU share is therefore about 27%, not the 24.3% the summary shows, and the "other" stage is too large by the same amount.

## 2. The last review's findings (`plans/2026-12-18-stress-200/01-render.md`)

| # | Status | Note |
|---|---|---|
| R1 generator rebuilt every tick | **open** | Sized here at 4.1 ms and 18.7 MB a tick; the design is in F1. |
| R2 `cue-warnings` quadratic, the p95 | **fixed** | Fixed by `36d03dce` and `edc7d171`: `compose/cue-warnings` now uses `fan-out`, and `cue_warnings` is 0.1% of the tick. **The p95 explanation no longer holds:** the probe's p95 is 14.2 ms against a median of 8.2 ms, and cue-warnings isn't the cause (F6). |
| R3 rotation trig per point | **open** | `shape.clj:114-127` is unchanged; sized at about 0.8 ms from the lost trig samples (F2). |
| R4 effect-chain set-up per item | **open** | Smaller than estimated: about 0.4 ms, not 0.5–1.5 (F5). |
| R5 serial render of 200 items | **open** | F4. |
| R6 `map-frames-once` with no grid effects | **open** | `frame_service.clj:232-235,434`; 1.0% of the tick, about 0.08 ms. |
| R7 defaults rebuilt, double merge, colour boxing | **open** | `(identical? (get-default-params :circle) (get-default-params :circle))` is false (*Ran*); merges 0.7%, `map-into` 0.6%. The colour boxing costs 32 B a point (F5). |
| R8 preview copies every point | **open** | `frame_service.clj:488-502` is unchanged. It runs off the clock thread and wasn't measured. |

## 3. Findings

### F1. An untimed preset's frame is generated every tick, though its params didn't change. **High**

- **Where:**
  - `services/frame_service.clj:129-134` (`render-preset-instance`).
  - `animation/presets.clj:177-199` (`get-default-params` rebuilds the map on every call; `generate-frame-with-params` merges).
  - `animation/generators.clj:233-237` (`frame-generator` merges again), `:45-63` (`generate-circle`), `:23-28` (`into-points`).
- **Cost:**
  - CPU: 9,478 of 16,981 tick samples, about 4.1 ms at 200 lasers.
  - Allocation: 54.5% of the tick's.
  - The probe gives 93,344 B a call, 186 B a point, for the stress item's params (*Ran*). That is 18.7 MB a tick, about 1.1 GB/s at 60 Hz.
- **Why the inputs don't change:** a `:generator` preset (circle, square, triangle, spiral, star, wave, beam-fan, horizontal-line) is a pure function of its params, and the probe's `(= (gen) (gen))` is true (*Ran*). Preset params are never modulators or automation (`:param-automation` and `automated` reach effect instances only), and the generator never sees `timing-ctx`. The item's `:params` is the same object on every tick until it is edited:
  - `shows/cue-at` is a `get`.
  - `model/playing-items` returns `(:items cue)` itself when nothing is muted.
  - `live-edits/tick-state` memoizes its state while the edits and the state are `identical?`, and `assoc-in` leaves the other items' maps as they were.
- **Design (the cache):**
  - **Key:** the item's raw `:params` map, plus `preset-id` (or `preset-id` alone when params are empty), in a `java.util.HashMap`.
    - Java `.equals` and `.hashCode` on Clojure maps compare Doubles by `Double.equals`, so the match is bit-exact. `1` and `1.0` miss, `0.0` and `-0.0` miss, and `NaN` hits the same NaN frame.
    - `APersistentMap` caches its hash, and `mapEquals` starts with `==`. A hit on a stable params map is one cached hash, one identity check and one put: about 50–100 ns, against 20 µs for the generator.
    - Value keys (not identity) also hit after undo, after a live edit restores a value, and for two items with equal params.
    - Store the value as `[preset-id frame]` and compare the id, so a preset switch that keeps the same params misses.
  - **Scope:** only presets with `:generator`. The `:timed-generator` four are not cached: Text `:still` already caches itself (`text.clj:115-125`), and ILDA caches per frame index.
  - **Two generations (the bound):** `render-ctx` carries `{:prev HashMap-or-nil :next (HashMap.)}`.
    - A lookup checks `next`, then `prev`; a hit in `prev` is copied into `next`. A miss generates the frame and puts it into `next`.
    - After the render, `next` becomes the next tick's `prev` and is never written again.
    - The memo then holds exactly what the last tick drew. It can't thrash at any item count (text's clear-at-256 would thrash at 300 items), and it frees itself when a cue stops.
    - Memory is one frame per distinct preset and params drawn: 18.7 MB at 200 × 500 points, about 1 MB for a real show of 30 items with 128 points. The frames survive into the old generation once and stay there while they play.
  - **Plumbing:**
    - `frame-service/render-context-with-inputs` (`frame_service.clj:97`) takes the previous generation and returns `:preset-memo`. `show_clock/render` (`show_clock.clj:84-108`) returns the memo beside `:cues`, and `tick!` stores it in `show-time/!runtime` as `:preset-frames`, as it does `:routing-cache`. Keep it out of the published snapshot.
    - `show-time/reset-runtime!` clears it.
    - `offline_render.clj:57-60` gives each export its own memo, so a long `.ild` export reuses the frames too.
    - A caller with no memo (the 2-arity `generate-frames-by-zone`, tests) renders as today.
  - **Threads:** only the clock thread writes `next`. Once `next` is stored in the runtime, nothing writes it again, and it is read only by the next tick on the same thread. With F4 (the pool), `next` becomes a `ConcurrentHashMap`.
  - **Failure:** a throwing generator stores nothing, and `render-cue`'s catch is unchanged.
- **Gain:** about −4.1 ms a tick at 200 (50% of the tick) and −18.7 MB a tick, 56% of the tick's allocation, which also helps F6. The hit also skips the defaults rebuild and both merges (1.3% of the tick).
  - In a real show the gain is every untimed preset item's generation. For an item with no active effects, its frame is also `identical?` on every tick, which is what the downstream lanes need to memo (F3).
  - Estimates from samples; *unverified*.
- **Risk:** low. The output is equal bit for bit. The memo must miss on a preset-id change (handled by the stored id), and the frames are immutable vectors.
- *Read* for the design; *Ran* for bytes a call and purity.

### F2. Rotation computes `toRadians`, `cos` and `sin` for every point when the angle is one number for the frame. **High**

- **Where:** `animation/effects/shape.clj:114-127` (`rotation-xf`).
- **The cost:**
  - In the stress scenario, `make-param-resolver` gives a `ConstantNumber` (a global `:sine`, `effects.clj:466-470`). Even so, all 100k points call trig.
  - That is the 1,959 lost samples, about 0.85 ms, plus `toRadians`.
- **Fix:**
  - `(if (instance? ConstantNumber get-angle) …)`: compute `cos-a` and `sin-a` once, and close over them in the per-point fn. The same doubles come out, so no golden changes.
  - Keep `update-point-xy` and its clamp, so even an angle of 0 is not made an identity.
  - Note that `ConstantNumber` is a deftype in `effects`; `effects/constant-zero?` shows the pattern for a public test. Add a `constant-value` helper.
- **Gain:** about −0.8 ms a tick at 200 (*unverified*), and every rotated point in a real show.
- **Risk:** very low.
- *Read*, with *Ran* on the profile.

### F3. A static effect chain is run again every tick on the same frame. **Medium in this scenario (no gain), High for a real show**

- **Where:** `frame_service.clj:146-153` (`apply-item-effects`), `effects.clj:353-380` (`apply-effect-chain`), `effects.clj:256-300`.
- **The cost:** the probe gives 72 KB a call for the modulated rotation and 69 KB for a static `{:angle 30.0}` (*Ran*). A static chain is not cheaper today, so a show's static Scale, Translate or Set Color items pay their full per-point cost every tick.
- **When a chain's output depends only on (frame, effects):** every effect reads time only through its param resolvers, except `trace-fade-xf` (`effects/intensity.clj:66-90`), which reads `(:timing-ctx ctx)`. A grep of `effects/*.clj` for `time-ms`, `:timing-ctx`, `effective-beats` and `rand` finds only that one. All effects are registered in-repo (no add-on effect API). So a chain is static when every enabled instance has:
  - no top-level param for which `mod/modulator-config?` is true;
  - no enabled `:keyframe-modulator`;
  - no `:automation`, and no `(get (:param-automation ctx) id)`;
  - a def without the new `:reads-time? true` (set on trace-fade only).
- **Design:**
  - Memo the chain output in the same two-generation memo as F1. The key is the input frame by identity (an `IdentityHashMap` from frame to `{effects-vector → entry}`, since F1 makes the frame identical) and the `:effects` vector by value.
  - Store `{:out :deferred?}`. On a hit, call `defer-final!` when `:deferred?`.
  - Errors don't change: `report-nan-param!` reported at the miss, and the effects vector changes when that is fixed.
  - A prerequisite in `apply-item-effects`: when every effect is active, pass `(:effects item)` itself instead of the `filterv` copy (as `playing-items` does). That gives a stable key, and saves a vector an item.
- **Gain:**
  - Stress: 0, since the angle is modulated.
  - Real show: the per-point work of every static item (often most of them) goes away. Its frame also becomes `identical?` across ticks, which the frames, sanitize and packet lanes can memo per laser. Those lanes hold 85% of the measured CPU, and a static look today costs as much there as an animated one.
  - *Unverified*.
- **Effect API:** a new registry flag `:reads-time?`. The rule for a new effect is that if it reads time other than through its resolvers, it says so, and a test can check it (the grep above as a `comments-test`-style lint).
- **Owner decision:** does a static-chain memo get to assume that no effect is random and none reads time outside `:reads-time?`?
- **Risk:** medium, since a missed `:reads-time?` would freeze an effect. A walk test should compare memo on against memo off, frame for frame, over every registered effect with static and modulated params.
- *Read*, with *Ran* on the bytes a call.

### F4. One thread renders all items in turn while the cores sit idle. **Medium**

- **Where:** `frame_service.clj:406-416` (`u/keepv`) and `show_clock.clj:93-99`.
- **Status:** unchanged from R5.
- **Size:** after F1 and F2 the stress render is about 2.7 ms of per-item work. Split into 4 chunks, it could bring the tick to about 1 ms of latency (*unverified*), with the same CPU.
- **What it needs:**
  - the `needs-xy-clamp?` volatile (`frame_service.clj:388`) as an `AtomicBoolean`;
  - `output-errors/*reporting?*` carried to the workers;
  - a `common.worker` pool stopped by `stop!`;
  - the memo's `next` as a `ConcurrentHashMap`.
- **When:** only after F1 and F2, and only if the tick's latency still matters. A real show with 30 items gains little.

### F5. Per-item setup and the generator's own waste. **Low (each), about 0.3–0.5 ms together at 200**

- **Effect set-up:** `make-effect-transducer` (`effects.clj:270-300`) is 4.6% of the tick and `frame-context` (`:256-261`) 1.1%.
  - That covers `report-nan-param!`, `in-declared-ranges`, `merge-with-defaults`, `mod/make-context` (1.1%) and `resolve-param` (1.7%). Together it is about 2 µs an item, 0.4 ms at 200.
  - F3's memo skips it on a static hit. Otherwise, cache the bounded, defaulted params per instance (R4) in the same memo, keyed by the instance's value.
- **R7, in presets:**
  - `presets/get-default-params` (`presets.clj:177-181`): cache the defaults per preset in a `def` built from `all-presets`.
  - Drop the second merge in `frame-generator` (`generators.clj:233-237`). The shape defaults are a subset of the preset's, except `:center`, which could move into `:parameters` or a merged default map.
- **Colour boxing:**
  - `generators.clj:63,82,147` and the others: `t/make-point` inlines `unit-box` on r, g and b for every point, so a colour not 0 or 1 boxes 2 or 3 new Doubles a point.
  - Fix: box them once a frame with `(t/unit-box r)`, and build `[(t/clamp-coord x) (t/clamp-coord y) rb gb bb]` through a new `t/make-point-coloured` inline.
  - That saves 32 B of the 186 a point. It matters on a memo miss and for the timed presets (Abstract, `generators.clj:324`).
- **`conj!` per point:** `into-points` (`generators.clj:23-28`) calls `conj!` through its var (`Var.getRawRoot` is 4.4% of the generator) and an interface call. `(.conj ^ITransientCollection out …)` saves about 8% of the generator on a miss.
- **R6:** skip `apply-global-effects-once` when `global-effects` is nil (`frame_service.clj:434`), 0.08 ms.
- **`merge-key-frames`** (`frame_service.clj:155-169`, 0.6%): `update` allocates a closure an entry. Use `(if-some [e (get m k)] … (assoc m k frame))`.
- *Read*; the shares are from the samples.

### F6. The p95 is no longer cue-warnings: probably GC from 33 MB a tick. **Medium (diagnosis)**

- **What's left:** cue-warnings is 0.1% of the tick after R2, yet the probe's p95 is 14.2 ms against a median of 8.2 ms.
- **The likely cause:** the tick allocates about 93 + 72 = 165 KB an item (*Ran*), 33 MB a tick, about 2 GB/s. That is a G1 young collection every few ticks, with up to 20 MB of live frames to copy. JIT also shows, in "other".
- **Fix:** F1 (−56%) and F3 (static shows).
- **Probe:** rerun the stage probe with `-Xlog:gc*:file=…` and match the ticks above p90 against GC pause times.
- *Read*, with *Ran* on the bytes.

### F7. No direct linking in the shipped build. **Low (cross-lane)**

- **Where:** `build.clj:181-183`, `b/compile-clj` without `:compiler-options {:direct-linking true}`.
- **The cost:** `Var.getRawRoot` is 1.4% of all samples, 2.8% of the tick's self time, and `itable stub` is 1.9%. Direct linking also lets the JIT inline across fns.
- **Why it's safe:** `src/` has no `with-redefs` or `alter-var-root`, and add-ons register through registries.
- **What it costs:** a REPL in the shipped app couldn't redefine fns.
- **Gain:** perhaps 2–4% of every stage (*unverified*).
- **Probe:** the stage probe from a direct-linked AOT build.
- *Read*.

## 4. Proposed cuts

### Quick wins

1. **F2, the rotation hoist.** `effects/shape.clj`, plus a `constant-value` accessor in `effects.clj`.
   - Effort S; risk very low.
   - Probe: the stage probe's `tick!` median A/B/A; `=` on 600 ticks of frames; a contact sheet (`animation/`).
2. **F5 small items:** the cached preset defaults, the single merge, R6's nil skip, `(:effects item)` passed when all are active, the `merge-key-frames` `get`.
   - Files: `presets.clj`, `generators.clj`, `frame_service.clj`.
   - Effort S. Probe: the scorecard with a 200-item `tick!` case (bytes a tick).

### Medium refactors

3. **F1, the preset-frame memo.**
   - Files: `frame_service.clj` (`render-context-with-inputs`, `render-preset-instance`, passing the memo down `render-item-tree-by-zone`), `show_clock.clj` (`render`, `tick!`), `show_time.clj` (`reset-runtime!`), `offline_render.clj`. Optionally add `presets/untimed?`.
   - Tests:
     - memo on equals memo off over the stress cue and the existing frame-service tests;
     - a preset switch with the same params misses;
     - an edit misses;
     - a stopped cue's frames are dropped after one tick;
     - an `.ild` export is byte-identical.
   - Effort M; risk low.
   - Probe: the stage probe's `tick!` median (expect about 4 ms lower at 200); a new scorecard row "tick! bytes at 200 items" (expect −18.7 MB); a contact sheet.
4. **F5's colour boxing and `.conj`** in every shape generator. Effort S–M.
   - Probe: the scorecard (circle bytes a point, 186 → about 154).

### Larger efforts

5. **F3, the static-chain memo**, with `:reads-time?` on `trace-fade`.
   - It needs the owner's yes on the effect-API rule. It reuses F1's memo.
   - Effort M–L; risk medium.
   - Probe:
     - a new walk test, memo on against memo off, over every registered effect;
     - a new stage-probe variant: "200 items, static rotation 30°";
     - then the engine lanes' per-laser memos, measured in the same variant.
6. **F4, the parallel render.** It only pays after 3; measure first.
7. **The point representation.** It is outside this lane, but it is the root of F1–F6's per-point cost: 186 B and about 6 allocations a generated point.
   - A primitive frame (a `double[]` of 5n, or a deftype over `Object[]` implementing `IPersistentVector`) would cut the tick's allocation by about 80% and the vector-building samples (about 30% of the generator and chain). It would help the sanitize and packet lanes most.
   - It changes the LaserPoint contract (`types.clj`, `docs/OUTPUT_DRIVERS.md` §2 and C-* frames are vectors of `[x y r g b]`), every effect's `map-points`, and LSPS.
   - It needs an owner decision, and other lanes should weigh in.

## 5. Order of work, and what it depends on

1. **F2, then F1:** they are independent of the other lanes, and the largest certain tick cut, about −4.9 ms at 200 (about 60% of the tick).
2. **Then F5's small items.**
3. **F3 comes with the engine lanes:** its real pay-off is frames `identical?` across ticks, which lets lane 02 (frames), the sanitize lane (safety stage: owner's yes) and the packet lane memo per laser, keyed by the frame's identity.
4. **Last, measure:**
   - F6's GC probe after F1, to see how much of the p95 is left.
   - F4 only if the tick's latency still matters after that.

### Probes that would settle each claim (for the one agent alone on the machine)

- **F1, F2, F5:** the `stage-times-at-200-lasers-test` `tick!` median and p95, A/B/A in fresh JVMs. Also a scorecard case running `tick!` on the 200-item stress state, in bytes a tick.
- **F3:** a stage-probe variant with static rotation, before and after, and the engine stages' medians in it.
- **F6:** the stage probe with `-Xlog:gc`, the ticks above p90 matched against pauses.
- **F7:** the stage probe from an AOT jar built with and without `:direct-linking`.
- **The lost trig:** a CPU profile with `--cstack vm` (or `-XX:+PreserveFramePointer`), to confirm the `[unknown_Java];dcos` samples are `rotation-xf`'s.

## Verification of the High findings (2026-12-19, a second reviewer at HEAD)

- **F1 (preset memo): confirmed, but the design as written moves light.** Purity holds: the eight generator presets read only their merged params, and no automation, envelope, fader, reaction or input mapping reaches a preset's params. Gain confirmed: `generate_circle` is 55.8% of the tick's samples (about 4.1 ms) and 93,272 B a call (18.7 MB a tick). The flaw: `compose/merge-pictures` (`compose.clj:126`) and `tagged-apart?` (`:150`) treat `identical?` frames as one picture, and tests pin that. A value-keyed memo hands one frame object to every item with equal params, so two equal circles on `:auto/left` and `:auto/right` would draw as one whole picture instead of two halves. Condition: never give one frame object to two (cue, item) slots in a tick; key on cell + item id + preset id + params, or copy on a second hit in a tick; add a memo-on/memo-off test of the split and the merge.
- **F2 (rotation trig): confirmed** (see 02 F1): about 0.85 ms, bit-identical.
- **F3 (static chain cache): confirmed; gain 0 here, real but unmeasured in shows.** Only trace-fade reads time outside its params (`intensity.clj:72`); no effect is random. Same identity condition as F1; the static test must walk `chains/flatten-chain`, cover `:automation` with `:clip-own-beats` and `:param-automation`, and a hit must replay `defer-final!`.
- **F6 (p95 is GC): confirmed by measurement** (see 00-overview § Measured after the reports).
