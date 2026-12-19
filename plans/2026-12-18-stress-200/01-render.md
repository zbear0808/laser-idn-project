# Lane 1: the show clock's render at 200 lasers

Reviewer report, read-only. Branch `stress-200-lasers` at `0636c4ed`; `src/` is the same as at `103a8044`, so the line numbers hold at `103a8044`. Nothing was run or timed. Every gain below is an estimate from the brief's stage probe and the profile's shares, so each one is *unverified*, and each names the probe that would settle it.

Arithmetic used throughout: the show clock's thread costs 0.56 cores, about 9.3 ms of CPU per tick at 60 Hz. The stage probe's `tick!` takes 8.1 ms (median) at 200 lasers. 100 k points are drawn per tick (200 items × 501 points).

## Findings

### R1. The circle is generated again every tick, though nothing about it changes. **High**

- **Where:** `animation/generators.clj:45-63` (`generate-circle`), `:233-237` (`frame-generator`); `animation/presets.clj:183-199` (`run-generator`, `generate-frame-with-params`); `services/frame_service.clj:129-134,185` (`render-preset-instance`).
- **The cost:** each item's circle is rebuilt from its params on every tick. That is 500 `Math/cos`, 500 `Math/sin` and 501 new point vectors per item. Each point also boxes x, y, green and blue, because `t/make-point` is inlined and calls `unit-box` on each point; only `1.0` and `0.0` are shared Doubles.
- **Why it grows:** the cost scales with items × points. At 200 lasers that is 200 k trig calls and roughly 14 MB of garbage a tick, about 850 MB/s (estimated at ~144 B a point: the vector, its array and 4 Doubles).
- **Why a cache is safe:** a `:generator` preset (circle, square, triangle, spiral, star, wave, beam-fan, horizontal-line) is a pure function of its params. The stress item's `:params` map is the same object (`identical?`) on every tick until it is edited. Only the four `:timed-generator` presets (ilda, text, abstract, abstraction) read time.
- **Fix:** keep the last frame per untimed preset, keyed by its params map. A map from params to frame works: its hash is cached and its equality check starts with `identical?`. It needs a bound, or eviction on edit. Alternatives:
  - An `{item-id [params frame]}` cache carried in `show-time/!runtime`, as `:routing-cache` is now. It is pure and owned by the show clock, so offline renders don't share it.
  - A thread-safe cache inside `presets`.

  A cached frame is also the same object on every tick, so the `identical?` checks further down the path work.
- **Gain:** the profile puts the generator at 49% of the show clock's work, about 3.5–4.5 ms a tick at 200 lasers, plus about 14 MB of garbage a tick (*unverified*).
- **Risk:** low. The output is unchanged, since the generator is a pure function of params. Keep the bound on the cache tight.

### R2. `cue-warnings` costs about 6–8 ms on one tick in 15, which explains the p95. **High**

- **Where:** `services/show_clock.clj:114-122` (`cue-warnings`) and `:124-134,136-143` (`stats-due?`, every `frame-stats-interval-ms` = 250 ms); `routing/compose.clj:232-255` (`cue-warnings`), `:196-202` (`cue-points`), `:73-87` (`contributions`).
- **The cost:** for each cue, the code goes over every output in `(:outputs routing)`. For each output, `cue-points` calls `pictures`, then `contributions`, which walks every key of the cue with `u/mapcatv` over `rig/resolve-ref-for`. That is cues × lasers × keys: 1 × 200 × 200 = 40 k lookups (each building an empty vector) to find the 200 pairs that match.
- **Why it is the p95:** the profile gives status/cue-warnings 6% of the thread, about 0.55 ms a tick on average. All of it lands on the stats tick, 1 in 15, so roughly 8 ms on that tick. One tick in 15 is 6.7%, more than 5%, so the p95 falls on these ticks. That matches the stage probe: 8.1 ms median against 14.2 ms p95 is a 6.1 ms gap. It also feeds the live run's p95 of 17–29 ms.
- **Why it grows:** at 1 key per laser the cost is quadratic in lasers. At 400 lasers it would be about 4× as much.
- **Fix:** turn the work around. Walk each cue's keys once, and for each ref take the lasers it reaches from the keys of `(get-in routing [:by-laser ref])` (`routing/rig.clj:411`). That groups the cue's `[k frame entries]` by laser. Then build `plan-of`/`plan-points` only for the lasers reached, and only from their own keys. That is 200 lookups instead of 40 k.
  - The same per-laser index would also fix the engines' `compose/contributions`, where 200 engines each walk 200 keys every tick. That is lane 2's (see `02-routing.md`), so one helper should serve both.
  - A smaller fix would cache the warnings while every cue's `{key count}` and the routing stay the same, but rotation makes new frames each tick, so only the counts could be compared.
- **Gain:** removes about 6–8 ms from one tick in 15, which should bring the p95 down to near the median plus jitter (*unverified*).
- **Risk:** low. The warnings must come out equal, including the `:index`/`str` tie-break ordering.

### R3. Rotation computes cos and sin for every point, even when the angle is one number for the frame. **High–medium**

- **Where:** `animation/effects/shape.clj:114-127` (`rotation-xf`).
- **The cost:** a `:sine` angle with no spread is resolved once per frame into a `ConstantNumber` (`effects.clj:469-471`). Even so, every point runs `Math/toRadians`, `Math/cos` and `Math/sin`. That is 200 k trig calls a tick, as many as R1's generator.
- **Fix:** when `get-angle` is a `ConstantNumber`, compute `cos-a`/`sin-a` once and close over them in `map-points`. The corner pin already has a constant path (`shape.clj:187`). The doubles that come out are bit-identical, so no golden changes.
- **Gain:** perhaps 1–2 ms a tick at 200 lasers, a large part of the effect chain's 33% (*unverified*).
- **Risk:** very low.

### R4. Each item's effect chain is rebuilt and its modulator resolved through several map copies, every tick. **Medium**

- **Where:** `animation/effects.clj:256-261` (`frame-context`: a map and 2 delays), `:270-300` (`make-effect-transducer`), `:101-111` (`in-declared-ranges`), `:96-99` (`merge-with-defaults`), `:445-471` (`make-param-resolver`); `animation/modulation.clj:152-156` (`with-defaults`), `:179-191`, `:201-211`, `:28-40` (`make-context` builds a hash map of about 12 keys).
- **The cost:** per item per tick, the code does all of this:
  - `report-nan-param!` walks the nested params.
  - `mod/bounded` assocs a new config.
  - It merges the params with the defaults.
  - `modulator-config?`, `knobbed?` and `config-requires-per-point?` are each checked, then `with-defaults` and `with-knobs` copy the config.
  - `restarted`, the `mod-ctx` delay and `make-context` follow.
- **Estimate:** a few µs per item, perhaps 0.5–1.5 ms a tick at 200 lasers (*unverified*).
- **Fix:** cache everything but the time-dependent read per effect instance, keyed by `identical?` on the instance, the same way as R1. That covers the bounded, defaulted config and the merged static params. Per tick only the phase and the wave would be evaluated. Leave `report-nan-param!` where it is, or move it to the cache miss: that changes when a NaN is reported, but it is still reported per item.
- **Risk:** low–medium. The cache must miss on an edit (it does, because the instance stops being `identical?`) and on automation (`automated` reads the timing context, so skip the cache when `:param-automation` or `:clip-own-beats` is set).

### R5. One thread renders all 200 items one after another, while the engine threads sit idle. **Medium (structural)**

- **Where:** `services/frame_service.clj:406-416` (`u/keepv` over items) and `services/show_clock.clj:89-94` (`mapv` over runs).
- **The cost:** during the render every engine is parked in `await-tick`, so the other cores are idle. The render is all of the tick before publish, so it adds straight to tick-to-send latency and to the p95.
- **Fix:** split the items into chunks of about 25 and render them on a small fixed pool, using `common.worker` rather than an ad-hoc `future`. Then join in item order. Things to handle:
  - The volatile in `render-frames` (`needs-xy-clamp?`, :388) must become an AtomicBoolean.
  - The `output-errors/*reporting?*` binding must be carried to the pool threads. An offline render binds it false.
  - The order of report and ok calls doesn't matter (they go to an atom).
- **Gain:** on 4 P-cores the render's latency could drop 3–4×. CPU stays the same (*unverified*).
- **Ordering and risk:** do R1–R4 first. After them the render may be about 2–3 ms, and the pool may not pay. Risk: medium. The output must stay in order, and the threads must stop on `stop!`.

### R6. The effects-grid pass rebuilds the cue's frame map even when there are no grid effects. **Low**

- **Where:** `services/frame_service.clj:232-235,434`.
- **The cost:** with `global-effects` nil, `map-frames-once` still builds an IdentityHashMap and a new 200-key map in which every frame stays the same. That is about 10–30 µs a tick.
- **Fix:** return `looked` as it is when `global-effects` is nil.

### R7. Rebuilds and boxing per item per tick in the generator path. **Low**

- **Where:** `presets.clj:177-181,198-199` and `generators.clj:233-237,63`.
- **The cost:**
  - `get-default-params` rebuilds the defaults map from `:parameters` on every call.
  - The params are merged twice, once in `generate-frame-with-params` and again in `frame-generator`.
  - `make-point` boxes each point's colours again, though they are the same for every point. That is 2 Doubles a point for a colour that isn't 0 or 1.
- **Fix:** cache the defaults once, as `effects` does (`::defaults`), and box r, g and b once per frame in the shape generators.
- **Gain:** R1 hides most of this. It still matters on a cache miss and for the timed presets.

### R8. The preview's delay copies every point on the FX thread. **Low (outside the show clock's thread)**

- **Where:** `services/frame_service.clj:484-498` (`preview-data`), forced at `views/components/preview.clj:131`.
- **The cost:** whenever the preview is visible it copies all 100 k points into one vector (`concatenate-frames`) and builds `ref-frames`. That is an estimated 1–2 ms of FX-thread CPU and about 100 k `conj!`s a tick (*unverified*).
- **Fix:** build `:points` only when a preview cell shows "all", or cap it.

## Not findings

- Checked and cheap:
  - `ze/log-once` is a macro that runs nothing with debug off.
  - `output-errors/ok!` is a dynamic read and a `contains?`.
  - `record-render!` and the JFR emit.
  - `me/engine-inputs`.
  - `laser-frames`: it makes 200 delays, which is cheap. Forcing them is lane 2's.
  - `routing-step`: cached while the inputs are the same objects.
- Bad values: nothing new. Each item's chain is inside `guarded-chain`, and each cue inside `render-cue`'s catch. R1's cache would cache a frame only after the generator returned without throwing.

## Top three, ranked, with the probe for each

1. **R1, the generator cache.** Run the stress stage probe A/B/A in fresh JVMs (`clj -M:mac-arm:test-timing stress`) and compare the `tick!` median. Run the allocation scorecard with a 200-item tick! case: bytes per tick should drop by about 14 MB. Check that the frames are `=` before and after, and look at a frame contact sheet, since `animation/` changes.
2. **R2, `cue-warnings` from a per-laser index.** Time `show-clock/cue-warnings` alone on a 200-laser snapshot. Compare the stage probe's `tick!` p95 and max before and after. Assert the output is `=` on the stress state and on the compose and routing test fixtures. Share the index with lane 2's `contributions` fix.
3. **R3, the rotation trig hoist.** Microbench `effects/apply-effect-chain` on a 501-point frame with a `:sine` angle, A/B, then rerun the stage probe's `tick!`. Check the output is bit-identical (`=` on the frames), and look at a contact sheet.
