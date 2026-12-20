# Packed frame end to end: accessors, point kernels, the static chain cache, the packed Frame

**Status:** Ready (2026-12-19)   **Last verified against:** f67d202d
**Depends on:** tick-cost-review/D3(a) (landed in f67d202d)   **Supersedes:** plans/2026-12-04-frame-copying phase 6, Q5 and Q8   **Related findings:** 07 M1, M2, L1 A-D, L2, L3; 02 F5, F6; 01 F3; 05

## Start here

Phase 3b of the tick-cost review, as the owner approved it (2026-12-19): D4(c), "packed frame end to end, staged: accessors, then kernels, then the packed frame; effects aren't an add-on surface, so `:apply-transducer` can be replaced outright"; D3(a), whose `:reads-time?` flag landed in `f67d202d` (`effects.clj:58-63`), unlocking 01 F3's static chain cache; and 02 F5's fused kernels (= 07 M2). It **supersedes** `plans/2026-12-04-frame-copying/00-overview.md` phase 6 ("points of five doubles, then frames") and its Q5 and Q8: a deftype point is rejected (§9), the measurement Q5 asked for is the tick-cost review's (`plans/2026-12-19-tick-cost-review/00-overview.md` § Measured), and Q8's "yes on Q1's terms" for the safety list is replaced by P2's and P5's safety gate here. That plan's status should say so when this one lands P1.

Six phases, each its own branch `packed-frame/<phase>` landing alone, in order:

| Phase | What | Safety stage? | Effort | Expected gain (*unverified* unless cited) |
|---|---|---|---|---|
| P1 `packed-frame/accessors` | `laser-show.animation.frame` accessors + `Builder`, over today's vectors; every point reader ported | reads only, via `api.clj`/encoder; safety files untouched | M | none alone; P4 becomes a one-namespace flip |
| P2 `packed-frame/kernels` | `:point-kernel`/`:frame-op` replace `:apply-transducer`; fused runner on vectors; bit-exact golden first | **yes**: `apply-effect-chain` runs calibration inside `projector-frame` | M–L | a k-effect chain makes 1 point a point, not k: `:chain-4fx` about −3/4 of its point bytes; no-op stages free |
| P3 `packed-frame/chain-cache` | static item/group chain output memo, two generations, in `show-time/!runtime` | no | M | a static item's chain cost → 0 a tick, and its frame `identical?` across ticks; 0 in the stress scenario (modulated angle) |
| P4 `packed-frame/frame` | `Frame` deftype (`double[]`, stride 5) and the producers flipped; in-place kernel runner | no (engine reads Frame through P1's accessors) | L | stress tick about −1.8 ms and 33 → about 8 MB a tick (07 L1-B, after the preset memo) |
| P5 `packed-frame/engine` | safety zone, sanitizer, `cut-frame`, encoder, `api.clj` read `Frame` directly | **yes**: full gate, `Safety-reviewed:` | M | sanitize 1.3 ms → about 0.25 ms; the encoder's representation share; 72 → 20 KB read a laser-frame (07 F3, F4) |
| P6 `packed-frame/docs` | AGENTS.md § Points, `types.clj`, `OUTPUT_DRIVERS.md` §2; keep or delete the compatibility view (Q1) | no | S–M | none |

- **Can start now:** P1 (needs no answer). P2's golden, runner and kernel lanes can start now; only its calibration lane (§10) waits for Q2. P3 follows P2 (it extends P2's runner with `chain-run`), P4 follows P3, P5 follows P4 straight away; none needs an answer. Q1 decides only P6.
- **Next is** P1: read §1, §4 P1 and §8 P1, then `plans/2026-12-19-tick-cost-review/07-frame-representation.md` (M1, L1, verification).
- **Status header:** Ready, since P1 needs no answer.

## 1. Current behaviour (file:line)

All lines are at `f67d202d` unless marked otherwise. Nothing here was timed; the costs are 07's and 02's counts and the measured table in `plans/2026-12-19-tick-cost-review/00-overview.md` § Start here.

### 1.1 The shape

- A point is a `PersistentVector` `[x y r g b]` of boxed `Double`s (`animation/types.clj:1-4`, indices `X…B` `:9-13`). A frame is a vector of them (`types.clj:114-121`, `make-frame`, `empty-frame`).
- Makers: `make-point` (`types.clj:38-49`, inline, clamps xy and `unit-box`es colours), `point-boxed` (`:51-58`, colours already boxed once a frame: 01 F5 landed), `blanked-point` (`:60-64`), `update-point-xy` (`:92-99`, finite coords clamped unless `clamp?` false; colours passed on as the input's objects), `clamp-point-xy` (`:101-106`, returns `pt` itself when in range), `update-point-rgb` (`:108-112`).
- Readers: `t/channel` (`types.clj:76-81`, `nth` with default, NaN for a non-number), `t/blanked?` (`:66-74`, NaN counts dark), `t/drawn?` (`:83-90`).

### 1.2 The effect API and chain runner (`animation/effects.clj`)

- `register-effect!` (`effects.clj:65-81`) requires `(fn? (:apply-transducer effect-def))`; `:reads-time?` (D3(a), landed) is read by `reads-time?` (`:58-63`, true unless `false`). Registered only from `src/laser_show/animation/effects/*.clj` (calibration, color, intensity, points, shape, zone) and tests: effects are no add-on surface (07 F5, re-checked: `grep -rl apply-transducer src test` is those 6 files, `effects.clj`, and 11 test files).
- Per instance, `make-effect-transducer` (`:371-390`) calls `(:apply-transducer def)` with `time-ms bpm params frame-ctx` and returns an xf, `failed-to-build` (`:203-204`) on a throw, or `unknown-effect` (`:206-207`) for an unregistered id. Params come from `setup-params` (`:357-369`): the per-instance setup cache `setups` (`:323-348`, a `ConcurrentHashMap` keyed by `InstanceKey` identity, checked against the def by `identical?`, cleared at `setup-limit` 4096), bypassed when `automating?` (`:130-132`: `:clip-own-beats` with `:automation`, or `:param-automation` for the id) or the instance is `made-each-tick` (`:350-355`); `:timed` keyframes (`keyframe-kind`, `:303-309`) re-evaluate each tick. The NaN report runs every call (`report-nan-param!`, `:254-259`).
- `apply-effect-chain` (`:443-468`): empty chain → `frame` itself; any unknown → `[]` (dark); else `(into [] (compose-pairs pairs clamp-final?) frame)` (`:461`, `compose-pairs` `:422-424`, `apply comp` over the xfs); on a throw, `apply-pairs-one-by-one` (`:426-441`) reruns from the input, skipping each stage that throws and reporting it. Deferred XY clamp: `deferred-xy?` (`:417-420`), then `:defer-final-xy!` from the cue (`frame_service.clj:424-426`) or a final `t/clamp-point-xy` pass.
- Per-point helpers: `at` (`:500-517`, a resolver's value unboxed; its 3-arity reads `(pt t/X)`), `map-points` (`:519-533`, an index unboxed for an `IFn$LOO`), `ConstantNumber` (`:480-486`), `constant-zero?` (`:494-498`).
- **Cost:** each map stage remakes every point (a new PV, `Object[5]`, 2–3 `Double`s: 112–144 B a point, 07 F1 *Ran*), and the chain's `into []` re-`conj!`s every point (02 F4: 0.92 ms of the 8.2 ms stress tick before Phase 1–3a). A 5-effect chain is 679 B a point (07 *Ran*).

### 1.3 Where chains run

- Item and group chains: `apply-item-effects` (`services/frame_service.clj:178-185`) filters `(:effects item)` by `model/active-at?` into a fresh vector each tick (`filterv`), and runs `guarded-chain` (`:168-176`) under key `[:item-effects id]`. A preset item's input is its preset frame (`:210-219`); a group's is `merge-key-frames` (`:187-201`) of its children per zone (`:221-235`), which is the child's frame itself for one child and a fresh `concatenate-frames` for more.
- Global, show-look and track chains: `apply-global-effects-once` (`:264`), `apply-show-look` (`:379`), `render-track-tree` (`:272`), with `map-frames-once` (`:243-256`) sharing work across `identical?` frames.
- Calibration: `projector-frame` (`backend/multi_engine.clj:200-231`) → `show-frame` (`:233-262`) / `test-pattern-frame` (`:177-190`) → `guard-safety` (`:155-164`) → `apply-projector-effects` (`:129-135`) → `run-chain` (`:121-127`) → `effects/apply-effect-chain`. The default chain of a new projector is `:rgb-curves` and `:corner-pin` at identity (07 F2, `DEFAULT_PROJECTOR_EFFECTS`, `events/handlers/projector.clj:31-43`).

### 1.4 The preset memo (01 F1, landed)

- `preset-memo` (`frame_service.clj:137-142`) `{:prev prev :next (HashMap.)}`; `memo-frame` (`:150-156`): a key already in `next` this tick → `(make)` uncached, so no two slots share a frame object (compose's `identical?` rule, `routing/compose.clj:127-131`, `:156`); `preset-renderer` (`:158-166`) keys `[cell id preset-id params]`, `:generator` presets only.
- Held in `show-time/!runtime` as `:preset-frames` (`animation/show_time.clj:58-62` docstring; written by `show_clock.clj:236` from `render`'s result `:105`; memo made `:91-93`); offline: `services/offline_render.clj:61`, `:116-125`.

### 1.5 Producers of frames

- Generators: `into-points` (`animation/generators.clj:20-25`, transient `conj!` of `.invokePrim` points), `generate-circle` … `generate-beam-fan` (`:42-200`), `frame-generator` (`:202`), `abstract-frame` (`:277`); `animation/abstraction.clj`, `text.clj`/`fonts.clj`, `svg.clj`, `ilda.clj` and `ilda_store.clj` (decoded frames cached by `remember!`/`cached`, `ilda_store.clj:53`, `:71`).
- Joins and moves: `frames/concatenate-frames` (`animation/frames.clj:12-28`, transient of the first, `blank-at` `:8-10`), `compose/fit-region` (`routing/compose.clj:202-213`, `mapv`, `(== 5 (count p))` else `assoc`), `fit_guard`'s `dim` (`animation/fit_guard.clj:186-194`) and `thin-with` (`:149-177`), `point-budget/fill` (`animation/point_budget.clj:6`, via `multi_engine.clj:151-153`), test pattern layers (`animation/test_pattern.clj`).

### 1.6 The engine side

- Safety zone: `safety/apply-safety` (`animation/safety.clj:336-350`): default zone → `frame`; else `wholly-inside?` (`:325-334`) then `clip-frame` (`:259-275`) and `hold-dark-jumps` (`:305-323`). `finite-point?` (`:223-226`) requires `vector?`, `count ≥ 5` and `cue-timing/finite` on each channel, read by IFn `(pt t/X)`.
- Sanitizer: `streaming_engine.clj:376` calls `frame-rules/sanitize-frame` with the driver's `max-points`. `good-point?` (`idn/frame_rules.clj:20-33`) has the `PersistentVector` fast path (05 F1, landed) and keeps `get` for any other point; `all-good?` (`:35-37`); `cut-frame` (`:39-54`, `subvec`, `peek`, `edge-dwell` dark copies); `sanitize-frame` (`:56-73`, `(vec frame)`, dark lead-in, two-point minimum).
- Encoder: `stream/indexed` (`idn/stream.clj:196-201`) coerces a non-`Indexed` point; one writer per layout `write-xy16-c8` … `write-xy8-c16` (`:203-239`, 04 P1, landed), chosen by `point-writer` (`:241-247`) into the `Encoder` record (`:249-278`); `limit-points` (`:288-299`, `subvec`); `write-message!` (`:301-320`, `(reduce write-point buf points)`).
- Add-on readers: `output/api.clj:15-50` (`point-count`, `x`…`b` as `(nth (nth frame i) t/X)`, `blanked-at?`); the namespace docstring (`:1-6`) already says a frame is opaque and its type can change. `sf/encode-points!` (`output/sample_format.clj:129-169`, `nth` per point and channel; `t/blanked?` for fields 6 and 8). LSPS reads through `sf` and `cut-frame` (`output/lsps.clj`).
- Readers off the hot path: `views/components/preview.clj`, `dev/laser_show/output_watch.clj`, `test/laser_show/test_support/contact_sheet.clj`, `services/offline_render.clj` and the `.ild` export.

### 1.7 What pins it today

- `laser-show.animation.effects-pin-test/effects-as-recorded-test` (`test/laser_show/animation/effects_pin_test.clj:142-147`) hashes every effect's output **to 1/65536** (`p2-step`, `:76-82`): it would pass a kernel that differs in the last bits. `odd-points-pass-colour-effects-test` (`:149-164`): `[:x nil 0.5 0.4 0.3]` through each colour effect keeps `[:x nil]` and reports no failure. `infinite-colours-fail-as-they-did-test` (`:166-172`): hue-shift, saturation and set-hue throw on an `##Inf` colour and the frame comes back as it was.
- `laser-show.idn.frame-rules-as-before-test` (`test/laser_show/idn/frame_rules_as_before_test.clj`): sanitize against the old body over odd points (vector in, vector out). `laser-show.idn.reference-test` and `test-resources/idn-reference/`: the outside oracle for bytes.
- `test/laser_show/perf/scorecard_test.clj` with `scorecard.edn`: bytes a call.

## 2. Root cause

One shape, a vector of boxed 5-vectors, is both the data and the API. Every stage that changes one channel must make a new vector, a new array and new boxes; every reader goes through `nth`/`IFn`/`RT.get` and re-proves that each channel is a number, because a point can hold anything (`frame_rules_as_before_test` pins arrays, maps and lists as points). The effect API (`:apply-transducer`, an xf over points) and every reader name the shape directly, so no stage can change representation alone. A static chain over a memoized frame still re-runs every tick because nothing remembers its output.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `output/api.clj:1-6`, `docs/OUTPUT_DRIVERS.md` §2 and C-1: a frame is opaque, its type can change | P4/P5 change no driver contract; only the bodies of `api.clj:15-50` change |
| `api/point-count`, `x`…`b`, `blanked-at?` (`api.clj:15-50`) | P1 makes them one-line calls into the NEW `laser-show.animation.frame` |
| `effects/at` 4-arity (`effects.clj:500-517`) | kernels read resolvers with x and y as doubles; unchanged |
| `ConstantNumber` (`effects.clj:480-486`) | a kernel factory tests for it to hoist per-frame values (as rotation does, `effects/shape.clj:116-141`) and to return nil (identity) |
| `warp/point-xf` (`animation/warp.clj:15-32`, a `double[2]` io) | the pattern the warp kernels take; `warp/subdivide` becomes the frame-op half |
| `setups` cache and `InstanceKey` (`effects.clj:323-369`) | P2 keeps it as is; P3's static test reads the same facts (`automating?`, `made-each-tick`, `keyframe-kind`) |
| `reads-time?` (`effects.clj:58-63`), `:reads-time? true` on trace-fade only (`effects/intensity.clj:120`) | P3's static test |
| `preset-memo`/`memo-frame` (`frame_service.clj:137-156`) and `:preset-frames` in `show-time/!runtime` (`show_time.clj:58-62`, written `show_clock.clj:236`) | P3's chain memo copies its two-generation shape and its "a key seen twice this tick runs uncached" rule, and lives beside it |
| `apply-pairs-one-by-one` (`effects.clj:426-441`) | kept as the fallback; P2 ports it to kernels, still rerunning from the untouched input |
| `05 F1`'s `good-point?` fast path (`frame_rules.clj:20-33`) | stays as the vector path; P5 adds the `Frame` path in front of it |
| one writer per layout (`stream.clj:203-247`, 04 P1) | P1 ports each writer to the accessors; P5 gives each a `Frame` loop |
| `t/clamp-coord`, `t/clamp-unit`, `t/unit-box` (`types.clj:15-36`) | the kernels' clamps, so values stay bit-identical |
| `effects-pin-test`'s inputs (`effects_pin_test.clj:23-66`: `p2-contexts`, `p2-frames`, `p2-variants`) | P2's bit-exact golden reuses its cases, digesting bits instead of 1/65536 steps |
| `laser-show.perf.stress-test/stage-times-at-200-lasers-test` (`test/laser_show/perf/stress_test.clj:123`; stages `:tick :frames :sanitize :packet :total`, `:91`) | the stage probe for every gain |
| scorecard metrics `:chain-4fx :calibration :encode :tick :projector-frame* :tick-pictures-200 :tick-stress-10` (`test/laser_show/perf/scorecard.edn`) | the bytes-a-call probes; new metrics named in §8 |

**NEW, and why:**
- `laser-show.animation.frame` (P1): one place that knows the frame's shape, so P4 flips the type in one namespace instead of ~30 files.
- `laser-show.animation.frame.Builder` definterface (P1): a Clojure fn can't take 5 primitive doubles (prim fns stop at 4 args), an interface method can.
- `laser-show.animation.effects.PointKernel` definterface (P2): a void method with one type at each sweep's call site, which the JIT inlines while the site stays monomorphic; it also names the contract (`a`, `base`, `idx`) that works on a scratch `double[5]` and on a Frame's array alike, so P4 needs no second port.
- `laser-show.animation.frame.Frame` deftype (P4): the packed frame.

## 4. Changes per namespace (per phase)

### P1 `packed-frame/accessors`: accessors and Builder over today's vectors

**Contract** (`laser-show.animation.frame`, **NEW**, `src/laser_show/animation/frame.clj`; in `animation/`, so pure and type-hinted):

```clojure
(frame/n f)                        ; ^long, (count f)
(frame/x f i) (frame/y f i)        ; ^double, i ^long: point i by nth, its channel by .nth when Indexed, else by get (arrays), as sanitize's good-point? reads
(frame/r f i) (frame/g f i) (frame/b f i)
(frame/channel f i c)              ; ^double, t/channel's rule: NaN where the point has no number
(frame/blanked-at? f i)            ; t/blanked? of point i
(frame/drawn-at? f i)              ; t/drawn? of point i
(frame/point f i)                  ; point i as a [x y r g b] vector (REPL, tests, rare readers)
(definterface Builder (^void add [^double x ^double y ^double r ^double g ^double b]) (build []))
(frame/builder n)                  ; ^Builder sized for n; today a transient vector; build → a persistent vector, [] for none
```

- `Builder.add` stores the 5 doubles as given (no clamp: the caller clamps, as the kernels do); over vectors it boxes with a private `box` that shares `0.0` and `1.0` exactly as `t/unit-box` does (`types.clj:31-36`) but without its clamp, so a builder-made point is `=` and bit-equal to the maker's.
- `build` of an empty builder is `[]` (C-2 and C-13 use a literal `[]` as dark, 07 verification).

**Ported in P1** (reads move to `frame/`; bytes and values unchanged):

| Namespace (file:line) | What moves |
|---|---|
| `laser-show.output.api` (`api.clj:15-50`) | `point-count` → `frame/n`; `x`…`b` → `frame/x`…; `blanked-at?` → `frame/blanked-at?`. Docstrings keep "opaque" |
| `laser-show.output.sample-format` (`sample_format.clj:129-169`) | `encode-points!`'s `(nth frame i)`/`(nth point t/X)` → `frame/x f i` …; fields 6 and 8 → `frame/blanked-at?` |
| `laser-show.idn.stream` (`stream.clj:196-247`, `:301-320`) | each writer becomes `[buf frame i]` over `frame/x`…; `write-message!`'s `(reduce write-point buf points)` becomes an index loop; `indexed` moves into `frame` as the vector path's point read. `limit-points` (`:288-299`) stays a `subvec` in P1 |
| `laser-show.views.components.preview` (`preview.clj:37`, `:58-60`, `:78-80`) | `t/channel`/`t/drawn?` of `(nth points i)` → `frame/channel`, `frame/drawn-at?`; `(if (vector? points) …)` at `:37` → `(frame/n points)`-based loop, no `vec` |
| `laser-show.animation.fit-guard` (`fit_guard.clj:70-80`, `:149-194`) | `same-place?`, `corner?` and `scan` read `frame/x`/`frame/y` by index; `dim` keeps building vectors in P1 (its `(== 5 (count p))` branch, `:191`, keeps odd points as today) |
| `laser-show.routing.compose` (`compose.clj:202-213`) | `fit-region` reads through `frame/`; still `mapv` with its `assoc` branch for odd points |
| `laser-show.animation.frames` (`frames.clj:8-28`) | `blank-at` reads `frame/x`/`frame/y` of the last and first point |
| `laser-show.animation.ilda` (`ilda.clj:216`, `:256-258`), `dev/laser_show/output_watch.clj`, `test/laser_show/test_support/contact_sheet.clj`, `services/offline_render.clj`, `views/dialogs/ilda_export.clj` | reads through `frame/` |

**Not in P1:** the safety-stage files (`safety.clj`, `frame_rules.clj`, `multi_engine.clj`'s safety fns, `streaming_engine.clj:376`), and the makers that share colour boxes (`t/point-boxed` in the generators, `t/update-point-xy` in effects): Builder would box colours they share today and raise `:tick-pictures-200`; they move in P2 and P4.

**Invariants:** for every point `sanitize-frame` keeps (the fuzz domain of `frame_rules_as_before_test`, which keeps 5- and 6-element vectors, vectors with metadata, `vector-of :double` and `double-array` points, `frame_rules_as_before_test.clj:62-78`), `frame/x … b` return the same double as `api/x … b`, `stream/indexed` and `sf/encode-points!` did wherever they returned one; where one threw (`stream/indexed` casts a `double-array` point to `IFn`, `stream.clj:196-201`) the accessor returns the value sanitize checked. IDN bytes identical (`reference-test`); every frame `=` before and after.

**Effort** M (about 12 files, mostly mechanical). **Risk** low. **Gain** none alone; P4 flips one namespace instead of ~30 files.

### P2 `packed-frame/kernels`: the point-kernel and frame-op effect API, fused, on vectors

**Pin first** (its own commit, on the old code): the NEW bit-exact golden `laser-show.animation.effects-bits-test` with `test/laser_show/animation/effects_bits.edn`, recorded from today's transducers (§8 P2). `effects-pin-test` stays; it is too coarse (1/65536, `effects_pin_test.clj:76-82`) to catch a kernel that differs in the last bits.

**Contract** (`laser-show.animation.effects`, `effects.clj`):

```clojure
(definterface PointKernel (^void run [^doubles a ^long base ^long idx]))   ; NEW: reads and writes a[base … base+4] = x y r g b

(effects/register-effect!
 {:id :rotation :name "Rotation" :category :shape :reads-time? false :transforms-xy? true
  :parameters [...]
  :touches :xy                                           ; NEW, one of :xy :rgb :all: the channels its kernel reads or writes
  :point-kernel (fn [time-ms bpm params frame-ctx] kernel-or-nil)})   ; nil: a no-op at these params, the stage drops out

(effects/register-effect!
 {:id :decimate ... :reads-time? false
  :frame-op (fn [time-ms bpm params frame-ctx] op-or-nil)})        ; op: (fn [frame] frame'), count-changing or neighbour-reading
```

- `register-effect!` (`effects.clj:65-81`) requires exactly one of `:point-kernel` (with `:touches`) or `:frame-op`; `:apply-transducer` is gone (D4(c): replaced outright, no dual path). A zone-stage effect (`:run-zones`, `effects/zone.clj:17-27`) registers `:frame-op (fn [_ _ _ _] nil)`. `registries.clj:12` already strips fns from the bank's data.
- `make-effect-transducer` (`:371-390`) becomes `make-effect-stage` (rename): `{:kernel k :touches t}`, `{:op f}`, nil (disabled or no-op), `failed-to-build`, or `unknown-effect`; its setup cache, NaN report and error keys stay as they are (`:323-369`).
- **The runner** (`apply-effect-chain`, `:443-468`): stages split into maximal runs of consecutive kernels; each run is one pass, each frame-op its own. On vectors, a run reads each point once into a scratch `double[5]` (only the channels the run's `:touches` union names: an `:rgb` run never casts x or y), calls each kernel with `base 0`, and writes one `[x y r g b]`, reusing the input's objects for untouched channels and **the input point itself when every written channel's `doubleToRawLongBits` equals what it read**; when every point comes back itself, or every stage is nil, the runner returns the input frame itself (07 Q1; on the calibration path, per Q2). A deferred clamp (`deferred-xy?`, `:417-420`) is a NEW `clamp-xy-kernel` appended to the last run. Unknown → `[]` and an empty chain → `frame` stay; a throw in any pass reruns `apply-pairs-one-by-one` (`:426-441`, ported) from the untouched input, each stage alone, skipping each that throws.
- **Frame-ops** read through P1's `frame/` accessors and write through `frame/builder`, so P4 doesn't port them again; a frame-op that moves points (the warps) calls the NEW `effects/run-kernel` `[frame kernel touches]` for its kernel half.
- **Item no-op shortcuts** (02 F6 / 07 Q1, the review's Phase 1 item 5, no decision needed): a factory returns nil, or the NEW `clamp-xy-kernel`/`clamp-rgb-kernel` when the stage clamps, for rotation at 0, translate at 0/0, scale at 1/1 (not smart), intensity at 1, colour-filter at 1/1/1, blackout off. `hue-shift` 0, `saturation` 1 and `oklab-hue-shift` 0 are **not** shortcut: their HSV/OKLab round trip isn't exact, so their output would change. A dropped stage still counts for `deferred-xy?`.
- **The calibration path** (`multi_engine.clj:121-127` → `apply-effect-chain`) is in the safety stage. Under Q2 ★(b) it takes the same runner with no option. Under Q2 (a) `run-chain` passes a NEW `:shortcuts? false` in its timing context, which `frame-context` (`effects.clj:289-294`) hands each factory: no factory returns nil, and the runner always returns a new frame. Either way the P2 branch carries the full safety gate (§8 P2).

**Built-in effects, ported** (23 point effects; files under `src/laser_show/animation/effects/`):

| Effect (file:line of its xf) | Becomes | `:touches` | Notes |
|---|---|---|---|
| hue-shift `color.clj:13`, saturation `:38`, color-filter `:62`, set-hue `:84`, set-color `:109`, oklab-hue-shift `:133` | kernel | `:rgb` | keep `t/blanked?` skip and `unit-box` clamp; the same `colors/` calls, so `##Inf` still throws as `infinite-colours-fail-as-they-did-test` pins; drop set-hue's unused `_h` (02 F7) |
| intensity `intensity.clj:10`, blackout `:26`, threshold `:42`, trace-fade `:69` | kernel | `:rgb` | trace-fade keeps `:reads-time? true` and reads `idx` |
| scale `shape.clj:62` (plain) | kernel | `:xy` | smart scale (`:32-60`) is a frame-op: centre (`content-center`, `:12-30`, as one loop, 02 F8), then `run-kernel` |
| translate `shape.clj:91`, rotation `:116`, corner-pin `:174-205`, bend `:234` | kernel | `:xy` | rotation keeps its `ConstantNumber` hoist (`:119-128`) |
| rgb-curves `calibration.clj:42` | kernel | `:rgb` | identity curves → nil (today `identity`, `:46-47`) |
| axis-transform `calibration.clj:68` | kernel | `:xy` | no flag set → `clamp-xy-kernel` (bit-identical: §7 E5); calibration path, so per Q2 |
| lens `calibration.clj:104`, scanner-geometry `:130`, grid-warp `:149` | frame-op | — | `warp/subdivide` then `run-kernel` of the move; `at-rest` (`:93-95`) → `clamp-xy-kernel` |
| decimate `points.clj:29` | frame-op | — | `fit-guard/thin` |
| reveal `shape.clj:414`, clip `:527` | frame-op | — | `identity` cases → nil; `(map blank-lit)` → a `:rgb` kernel |
| reroute `zone.clj:13` | `:frame-op` returning nil | — | zone stage only |

**Tests that call transducers** port to `effects/apply-effect-chain` or `test_support/points.clj`'s `run-effect` (`:51`, which applies `:apply-transducer` directly at `:55-56`): `effects/points_test`, `effects/shape_test`, `effects_coverage_test`, `effects_test`, `backend/calibration_dark_test`, `backend/multi_engine_test`, `events/registries_handlers_test`, `services/frame_service_test` (`:670`, a test effect), `subs_test` (`:461`).

**Effort** M–L. **Risk** medium (every effect; the calibration path). **Gain** on vectors: a k-kernel run makes 1 point a point, not k (02 F5 verdict: about 0.6–0.7 ms and 6.7 MB a tick in an 80 k point-effect show, 0.1–0.2 ms in a typical one, 0 in the stress scenario); an in-range clamp or no-op stage allocates nothing; `:calibration` of the default chain → the input's points (7.5 KB → one vector, or 0 under Q2 ★(b)). *Unverified* until §8's probes.

### P3 `packed-frame/chain-cache`: the static item and group chain cache (01 F3, D3(a))

**Current:** a static chain (a Scale at 0.8, a Set Color) reruns every tick on the frame the preset memo hands back unchanged (`frame_service.clj:178-185`; 01 F3: 69 KB a call for a static `{:angle 30.0}`, *Ran*). Its output is a new object each tick, so nothing downstream can memo by identity.

**Contract:**

- `laser-show.animation.effects` (existing): NEW `static-chain?` `[effects timing-ctx]`: true when every enabled instance in `chains/flatten-chain` (`animation/chains.clj:47`) has a registered def with `(reads-time? def)` false (`effects.clj:58-63`), `keyframe-kind` `:none` (`:303-309`), no top-level param with `mod/modulator-config?` true (`modulation.clj:20`), is not `automating?` in `timing-ctx` (`:130-132`: `:automation` with `:clip-own-beats`, or `:param-automation` for its id), and isn't `made-each-tick` (`:350-355`). NEW `chain-run` `[frame chain timing-ctx]` → `{:out frame :clean? bool :deferred? bool :reports [...]}`: `apply-effect-chain`'s body, saying whether it ran with no throw and no unknown effect, whether it deferred its XY clamp, and the NaN reports it made; `apply-effect-chain` becomes `(:out (chain-run …))`. NEW `replay-reports!` `[run]`: the NaN reports and the `ok!`s a run made, for a hit.
- `laser-show.services.frame-service` (existing): NEW `chain-memo` `[prev]` and `chain-frames` `[memo]`, the shape of `preset-memo`/`preset-frames` (`:137-148`); `apply-item-effects` (`:178-185`) takes a slot key `[cell item-id zone]` and the memo from `render-ctx` (`:chain-memo`, NEW), and passes `(:effects item)` itself when every effect is active (01 F3's prerequisite: a stable value, one vector fewer an item). `render-item-tree-by-zone` (`:203-241`) passes the preset's target or the group's zone-id as `zone`.
- An entry: `{:in frame :effects v :registry r :out out :run run}`. A **hit** needs the key in `prev` or `next`, `(identical? in frame)`, `(= effects v)` (`identical?` first), and `(identical? r @effects/!effect-registry)` (`effects.clj:26`). A hit calls `replay-reports!`, then `(:defer-final-xy! timing-ctx)` when the run deferred, then `output-errors/ok!` of `[:item-effects id]` as `guarded-chain` does (`:168-176`), and returns `out`.
- A **miss** runs `chain-run`; it stores the entry in `next` only when `static-chain?` and `:clean?`. A key already in `next` this tick runs uncached and stores nothing (`memo-frame`'s rule, `:150-156`): no two slots share an output object.

**State:** `:chain-frames` in `show-time/!runtime` beside `:preset-frames` (§5); written by `show_clock/tick!` (`show_clock.clj:233-236`) from `render`'s result (`:86-110`), `dissoc`ed from the snapshot as `:preset-frames` is (`:241`); offline, `offline_render.clj:61` and `:116-125` thread it as they thread `preset-frames`. Two generations: `next` holds only what this tick drew.

**Out of P3:** a group with two or more children gets a fresh `concatenate-frames` input each tick (`:187-201`), so it always misses; caching the merge is a follow-up. Global, show-look, track and calibration chains aren't cached.

**Effort** M. **Risk** medium: a time read nobody declared would freeze an effect, so the walk test compares memo on and off frame for frame (§8 P3). **Gain:** 0 in the stress scenario (its angle is a `:sine`); in a real show every static item's chain (01 F3: "often most of them") goes to a map lookup, and its frame becomes `identical?` across ticks. *Unverified*: the stage probe gets a static-rotation variant.

### P4 `packed-frame/frame`: the packed Frame, and the producers flipped

**Contract** (`laser-show.animation.frame`, from P1):

```clojure
(deftype Frame [^doubles a ^long n meta]                 ; NEW; a: x y r g b of point i at 5i … 5i+4; immutable once built
  clojure.lang.Counted  clojure.lang.IObj  clojure.lang.IMeta
  clojure.lang.IPersistentCollection  clojure.lang.IHashEq  Object     ; =, hash: as the equal vector of [x y r g b] Doubles
  clojure.lang.Sequential  clojure.lang.Seqable  clojure.lang.Indexed  clojure.lang.IReduceInit  java.lang.Iterable)  ; the compatibility view (Q1)
(frame/frame? x)                                         ; NEW
(frame/builder n)                                        ; now writes a double[]; build → a Frame, [] for none
(frame/->vectors f)                                      ; NEW: f as a vector of [x y r g b] (REPL, tests, P5's equivalence tests)
(frame/view-reads)                                       ; NEW: how many points the compatibility view has made since start
```

- `=` and `hash`: a Frame is `=` to a `Sequential` of the same count whose every point is 5 numbers `==` its doubles (so `0.0` = `-0.0`, NaN never equal, as `=` on boxed Doubles is); `hasheq` is the vector's (`hash-ordered-coll` of each point's hash of its 5 Doubles), so `(= (hash f) (hash (frame/->vectors f)))` always. Metadata as a vector's: `with-meta` returns a new Frame on the same array.
- The view (`nth`, `seq`, `reduce`, `iterator`) makes a fresh `[x y r g b]` a call and adds to `view-reads`; hot code never uses it (§8's counter test).
- Empty is `[]`, never an empty Frame (C-2 and C-13's literal `[]`; `frame/builder` of none builds `[]`).

**Producers flipped** (each builds through `frame/builder`; clamps as today):

| Namespace (file:line) | Change |
|---|---|
| `animation.generators` (`generators.clj:20-25`, `:42-200`, `:277`) | `into-points` fills a Builder; `t/point-boxed`/`t/make-point` calls become `(.add b (t/clamp-coord x) (t/clamp-coord y) r g b)` with colours `clamp-unit`ed once a frame |
| `animation.abstraction`, `animation.text`/`fonts`, `animation.svg`, `animation.strokes` (`strokes.clj:29-56`) | the same |
| `animation.ilda` (`ilda.clj:136-163`), `animation.ilda-store` (`ilda_store.clj:53`, `:71`) | decode into a Frame; the store caches Frames |
| `animation.effects` runner | a Frame in: one `System/arraycopy`, then each run's kernels swept over the copy in place, kernel by kernel (`base` 5i), each sweep a monomorphic call site; never writes the input; a throw reruns one by one from the input. A vector in (tests, the test pattern): P2's vector runner, unchanged |
| `animation.frames/concatenate-frames` (`frames.clj:12-28`) | every input a Frame (or empty): one array, 2 blank points a join, by `arraycopy`; any vector input: today's body |
| `routing.compose/fit-region` (`compose.clj:202-213`) | Frame in: copy, loop over the xy slots; vector in: today's `mapv` |
| `animation.fit-guard` (`dim` `:186-194`, `thin-with` `:149-177`), `animation.point-budget/fill` (`point_budget.clj:6-18`) | Frame in → Frame out by copy; vector in → today's body |
| `services.frame-service` preview join (`frame_service.clj:532`, 07 R8) | joining Frames is an `arraycopy` |

**Not flipped in P4:** the test pattern (`animation/test_pattern.clj`) and every `[]` dark frame stay vectors; the engine side (safety zone, sanitizer, `cut-frame`, `limit-points`) still reads a Frame through the view until P5. **So P4 and P5 land back to back:** between them, sanitize's `(vec frame)` (`frame_rules.clj:63`) and the zone's `finite-point?` make a point vector a point, an engine-side regression P4's gate measures and states.

**Effort** L. **Risk** medium: `=`, `hash`, metadata and `identical?` sharing (`compose.clj:127-131`, `frame_service.clj:243-256`, `preview.clj:217`) must act as a vector's. **Gain** (07 L1-B, with the preset memo in): stress tick about −1.8 ms and 33 → about 8 MB a tick at 200 lasers; every kernel stage after the first copy allocates nothing. *Unverified*; §8's probes settle it.

### P5 `packed-frame/engine`: the engine side reads Frame directly (the safety stage)

**Pin first:** P5's equivalence tests (§8 P5) on the P4 tree, Frame through the view against `frame/->vectors`, before any safety file changes.

| Namespace (file:line) | Change |
|---|---|
| `idn.frame-rules` (`frame_rules.clj:20-73`) | `sanitize-frame` on a Frame: one scan, 5 `Double/isFinite` a point; all good, first point dark and n ≥ 2 → the Frame itself; else a new Frame of the good points with the dark lead-in and the two-point minimum. `cut-frame` on a Frame → a Frame (first n, or n − `edge-dwell` plus `edge-dwell` dark copies). Any other input keeps today's body, so `frame-rules-as-before-test` (vector in, vector out) holds. Docstrings (`:39-45`, `:56-60`): "the same vector" → "the same frame" |
| `animation.safety` (`safety.clj:223-350`) | on a Frame: `wholly-inside?`, `clip-frame`, `hold-dark-jumps` read the array and build through `frame/builder`; `finite-point?` is 5 `isFinite`. Any other input keeps today's body (`safety-as-before-test`) |
| `idn.stream` (`stream.clj:203-247`, `:288-320`) | each writer's Frame loop reads the array; `limit-points` → NEW `frame/take` |
| `output.api` (`api.clj:15-50`), `output.sample-format` (`:129-169`) | already on `frame/`; its Frame path reads the array. `cut-frame`'s docstring in `api.clj` follows `frame_rules.clj` |
| `backend.streaming-engine` (`streaming_engine.clj:376`) | unchanged: `(or frame (t/empty-frame))` stays `[]` |
| `backend.multi-engine` (`multi_engine.clj:146-164`) | unchanged: `stamp`'s `with-meta` works on a Frame |

**Invariants:** for every Frame `f` and zone `z`, `(apply-safety z f)` and `(sanitize-frame f n)` give the same doubles, bit for bit, as on `(frame/->vectors f)`; so the same points light, in the same places, and the IDN bytes are equal (`reference-test`). The safety zone is still the last stage before the sanitizer; a throw still goes dark (`guard-safety`, `multi_engine.clj:155-164`).

**Gate:** `clj -M:tlc .agents/skills/verify-safety-stage` (exit 0); reviewers through correctness, light reaching somewhere new, fail-dark, concurrency and structure; the allocation scorecard and a quiet timing probe; a `Safety-reviewed:` trailer.

**Effort** M. **Risk** medium (safety stage). **Gain** (07 F3, F4; after 05 F1): sanitize 1.3 ms → about 0.25 ms at 200 lasers, most of the packet stage's representation share, 72 → 20 KB read a laser-frame. *Unverified*.

### P6 `packed-frame/docs`

- AGENTS.md § Conventions "Points": a frame is a packed `Frame` built through `laser-show.animation.frame`; a point is read `frame/x f i`.
- `animation/types.clj:1-4` docstring; `t/make-frame` (`:114-117`) and the makers no code calls any more are deleted (`clj -M:callgraph dead`).
- `docs/OUTPUT_DRIVERS.md` §2: wording unchanged where it already says opaque; `cut-frame` returns the driver's frame type.
- Per Q1: keep the compatibility view with its counter test, or delete it and port the tests (§11).

**Effort** S under Q1 ★(a); M under (b).

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:chain-frames` (P3, NEW): `HashMap` of `[cell item-id zone]` → `{:in :effects :registry :out :run}`, this tick's static chain runs | runtime atom `show-time/!runtime` (`animation/show_time.clj:42-65`), beside `:preset-frames`; never in the published snapshot | the show clock thread: `show_clock/tick!` (`show_clock.clj:233-236`) from `render`'s result; `offline_render.clj:116-125` in its own loop | no |
| `:chain-memo` (P3, NEW) in the render context | the tick's `render-ctx` map, made in `show_clock/render` (`show_clock.clj:91-93`) as `:preset-memo` is | the show clock thread | no |
| `frame/view-reads` counter (P4, NEW) | a `java.util.concurrent.atomic.LongAdder` in `laser-show.animation.frame`: a dev and test metric, read by the counter test | any thread that reads a Frame through its view | no |
| the effect registry's new keys `:point-kernel`, `:frame-op`, `:touches` (P2) | `effects/!effect-registry` (`effects.clj:26`), code, not state | `register-effect!` at load | no |

No app state, saved file, rig file or snapshot key changes. `:reads-time?` already exists.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| none | — | — | — |

No event, handler or registered effect changes. The work runs on the show clock thread (render, 60 Hz), each engine thread (calibration, zone, sanitize, encode, at each laser's frame rate) and the FX thread (preview reads), all outside the event pipeline.

## 7. Data examples and invariants

Points are written `[x y r g b]`; `F[...]` is a packed `Frame` holding those doubles (P4 on). `edge-dwell` is 1 (`safety.clj:25-29`).

| # | Phase | Input | Output |
|---|---|---|---|
| E1 | P1 | `(let [b (frame/builder 2)] (.add b 0.1 0.2 1.0 0.5 0.0) (.add b -0.0 0.3 0.0 0.0 0.0) (.build b))` | `[[0.1 0.2 1.0 0.5 0.0] [-0.0 0.3 0.0 0.0 0.0]]`; the `1.0` and `+0.0` boxes are `t/unit-box`'s shared ones, `-0.0` its own |
| E2 | P2 | `[[0.5 0.0 1.0 1.0 1.0]]`, chain rotation `{:angle 90.0}` then intensity `{:amount 0.5}` | one run, one new point: `[3.061616997868383E-17 0.5 0.5 0.5 0.5]`, bit-equal to today's two-stage output |
| E3 | P2 | `[[:x nil 0.5 0.4 0.3]]`, intensity `{:amount 0.5}` (an `:rgb` run) | `[[:x nil 0.25 0.2 0.15]]`, no failure: x and y are never cast (`odd-points-pass-colour-effects-test`) |
| E4 | P2 | `[[:x nil 0.5 0.4 0.3] [0.1 0.2 0.5 0.4 0.3]]`, rotation `{:angle 90.0}` then intensity `{:amount 0.5}` | the fused run throws casting `:x`; one by one, rotation throws and is skipped and reported, intensity runs: `[[:x nil 0.25 0.2 0.15] [0.1 0.2 0.25 0.2 0.15]]`, as today |
| E5 | P2, calibration | axis-transform `{}` (no flag) over `[[0.3 -0.0 1.0 1.0 1.0] [1.7 0.2 1.0 1.0 1.0] [##NaN 0.0 1.0 1.0 1.0]]` | `clamp-xy-kernel`: `[[0.3 -0.0 …] [1.0 0.2 …] [##NaN 0.0 …]]`, bit-equal to today's `update-point-xy` (`Math/clamp` keeps `-0.0`; non-finite left as is); the first and third points are the input's objects |
| E6 | P2, item | rotation `{:angle 0.0}` over `[[-0.0 -0.5 1.0 1.0 1.0] [##Inf 0.2 1.0 1.0 1.0]]` | today `[[0.0 -0.5 …] [##Inf ##NaN …]]` (`-0.0 - (-0.5·0.0)` is `+0.0`; `##Inf·0.0` is NaN); P2: the input frame itself. The golden's `[:rotation nil]` line changes on purpose, in the commit that adds the shortcut |
| E7 | P3 | slot `[[0 0] #uuid"…a" :zone/a]`, a static `scale {:x-scale 0.8}` over the preset memo's frame `f1` | tick 1: miss, stored; tick 2: the same `f1`, an `=` effects vector → hit, the same `out` object (`identical?`); tick 3, the scale edited to 0.7 → miss; the same slot key a second time in one tick → run uncached, nothing stored |
| E8 | P3 | the same slot with `{:x-scale {:type :sine …}}`, or a trace-fade, or `:clip-own-beats` with `:automation`, or an enabled `:keyframe-modulator` | `static-chain?` false: run every tick, never stored |
| E9 | P3 | a static chain with a NaN param (`{:x-scale ##NaN}`) | stored (clean: no throw); every hit replays `[:effect-params id]`'s report, so the Errors panel still shows it |
| E10 | P4 | `(= F[[0.0 0.1 1.0 1.0 1.0]] [[-0.0 0.1 1.0 1.0 1.0]])`; `(= F[[##NaN 0.0 0.0 0.0 0.0]] [[##NaN 0.0 0.0 0.0 0.0]])` | `true`; `false`. `(hash F[…])` = `(hash (frame/->vectors F[…]))` |
| E11 | P5 | `(sanitize-frame F[[0.1 0.1 1.0 1.0 1.0] [##NaN 0.0 1.0 1.0 1.0] [0.2 0.2 1.0 1.0 1.0]])` | `F[[0.1 0.1 0.0 0.0 0.0] [0.1 0.1 1.0 1.0 1.0] [0.2 0.2 1.0 1.0 1.0]]`: the same doubles as the vector path gives `(frame/->vectors …)` |
| E12 | P5 | `(sanitize-frame F[[0.0 0.0 0.0 0.0 0.0] [0.5 0.5 1.0 1.0 1.0]])` | the Frame itself (`identical?`): all good, dark first, 2 points |
| E13 | P5 | `(cut-frame F[p0 … p9] 4)`, p3 lit at `[0.3 0.3 1.0 1.0 1.0]` | `F[p0 p1 p2 [0.2 0.2 0.0 0.0 0.0]]` when p2 is `[0.2 0.2 …]`: n − edge-dwell points, then one dark copy, as `frame_rules.clj:47-54` |

**Invariants (each a test in §8):**
- **Bit-identical frames.** P1, P3, P4, P5 change no double of any frame any stage hands on, judged by `Double/doubleToLongBits` (NaN canonical, `-0.0` kept distinct). P2 changes only the golden lines it lists (E6), and only for a stage at a no-op value.
- **Bit-identical bytes.** Every IDN packet, LSPS message and `sf/encode-points!` output is the same (`reference-test`; the scorecard's `:encode` case; P5's byte equivalence).
- **Which points light is unchanged.** The zone and the sanitizer keep and drop the same points, in the same places, on every frame (P5's equivalence tests; `safety-as-before-test`, `frame-rules-as-before-test` untouched).
- **Never mutate an input.** The runner, a kernel, a frame-op, the cache and every Frame producer leave their input as it was; a memo's or the store's frame is never written.
- **One object per slot a tick.** No two slots get the same frame object in one tick (the preset memo's rule, compose's `identical?` merge).
- **Empty is `[]`.** A frame with no points is the vector `[]` at every stage (C-2, C-13).
- **Odd points keep today's behaviour** on the vector paths: an `:rgb` run reads and writes only r g b; a stage that threw on a point still throws and is skipped.
- **Hot code never reads the view.** `frame/view-reads` stays 0 over the stress tick and the engine path (P4: the tick; P5: the tick and every laser's frame, sanitize and packet).

## 8. Tests (named test vars + fixtures)

Every var below is **NEW** unless it has a file:line. Seeded tests follow AGENTS.md § Testing: a fixed default seed, `<AREA>_FUZZ_SEED`/`_SEEDS`, a failure printing its seed and shrunk input.

### P1
- `laser-show.animation.frame-test/accessors-read-as-each-old-reader-test`: over `frame_rules_as_before_test`'s point domain (`:62-78`) after `sanitize-frame`, `frame/x … b` against `api/x … b`, `stream/indexed` and `sf/encode-points!`'s reads, kept here as private copies of the old bodies, by `doubleToLongBits`, where the old one returned. Seeds `FRAME_FUZZ_SEEDS`.
- `laser-show.animation.frame-test/builder-builds-what-the-makers-made-test`: E1; `(.build (frame/builder 0))` is `[]`.
- Kept green, unchanged: `laser-show.idn.reference-test/encoder-writes-what-the-producer-wrote-test` (`reference_test.clj:74`), `laser-show.idn.frame-rules-as-before-test/sanitizes-as-before-test` (`:156`), the add-on tests, `laser-show.perf.scorecard-test` (no baseline rises).
- Probe: none (no gain claimed).

### P2
- **Golden first**, in its own commit on the old code: `laser-show.animation.effects-bits-test/effects-bit-for-bit-test` with `test/laser_show/animation/effects_bits.edn`, recorded by `effects-bits-test/record-golden!`. Cases: `effects-pin-test`'s (`effects_pin_test.clj:96-122`: every effect × `p2-variants` × `p2-frames` × `p2-contexts` × clamp-after, and the spatial keyframes), plus a NEW edge frame of NaN, ±Inf, `-0.0`, coordinates ±1.7 and ±2.5, colours 1.4 and −0.2, plus chains of 2–4 effects (xy then rgb, rgb only, a throwing stage in the middle, clamp-after false with and without `:defer-final-xy!`), plus every calibration effect and `DEFAULT_PROJECTOR_EFFECTS`, plus an over-budget frame holding a non-finite point through `frame-service/laser-frame` (`frame_service.clj:502`; the fit guard's thinning, for E6). Digest per case: `[count (mapv point-bits out) failures]`, `point-bits` mapping a Double to `Double/doubleToLongBits` (canonical NaN: Linux x86's JIT gives NaN sign bits that differ by code path; `-0.0` stays distinct from `0.0`) and anything else to `[class value]`.
- `laser-show.animation.effects-bits-test/calibration-chains-bit-for-bit-test`: `multi-engine/projector-frame` over a hand-made snapshot per calibration chain (default, axis-transform at rest and with each flag, a throwing effect, an unknown effect → `[]`), digested the same way, recorded first.
- `laser-show.animation.effects-test/fused-run-makes-one-point-a-point-test`: E2; and with `identical?`, an in-range clamp-only run returns the input's points.
- `laser-show.animation.effects-test/rgb-run-never-reads-xy-test`: E3. `…/a-throw-reruns-one-by-one-from-the-input-test`: E4.
- `laser-show.animation.effects-test/no-op-stages-return-their-input-test`: E6 for each shortcut effect; hue-shift 0, saturation 1 and oklab 0 still build.
- `laser-show.animation.effects-test/register-effect-takes-one-of-kernel-or-op-test`.
- Kept green: `effects_pin_test` (all four), `effects-test/unknown-effect-darkens-its-chain-test` (`effects_test.clj:317`), `coordinate-clamp-is-per-transform-test` (`:229`), `multi-engine-test/failing-calibration-effect-skips-only-itself-test` (`multi_engine_test.clj:479`), `unknown-calibration-effect-darkens-the-laser-test` (`:551`), `failing-calibration-is-still-clipped-test` (`:636`), `calibration-dark-test/an-unknown-calibration-effect-darkens-the-test-pattern-test` (`calibration_dark_test.clj:66`).
- **Safety gate** (calibration runs through the new runner): `clj -M:tlc .agents/skills/verify-safety-stage` (exit 0, every row as recorded), with its step table's names (`make-effect-transducer`, `apply-effect-chain`'s one-by-one fallback; `.agents/skills/verify-safety-stage/SKILL.md:32`, `:53`, `:82`) brought up to date by the `maintain-formal-verification-skill` skill in the same branch; reviewers through correctness, light reaching somewhere new, fail-dark paths, concurrency and structure; the scorecard; a quiet timing probe; `Safety-reviewed:` trailer.
- Probes: scorecard `:chain-4fx` (expect its per-point bytes about 1/4), `:calibration`, `:projector-frame`; NEW metrics `:chain-3fx-identity` (scale 1, rotation 0, intensity 1 over 501 points: expect about 0 B a point) and `:calibration-default` (the default chain over 501 points: expect 0 B under Q2 ★(b)); the stage probe `laser-show.perf.stress-test/stage-times-at-200-lasers-test` `:tick` (expect no change: one effect); a contact sheet before and after (`animation/` changed).

### P3
- `laser-show.services.frame-service-test/chain-cache-returns-the-same-frame-while-static-test`: E7. `…/chain-cache-never-shares-a-frame-between-slots-test` (the twice-in-a-tick rule, as `preset-memo-never-shares-a-frame-between-slots-test`, `frame_service_test.clj:432`). `…/chain-cache-skips-what-reads-time-test`: E8, one case each. `…/chain-cache-replays-reports-test`: E9, and a deferred clamp's `defer-final!` called on a hit. `…/chain-cache-misses-on-a-new-registry-test`.
- `laser-show.services.chain-cache-walk-test/memo-on-draws-as-memo-off-test`: a seeded walk over ticks of a cue with every registered effect, static and modulated, edits, enable toggles, window edges, automation on and off; every tick's frames by bits, memo on against memo off. Seeds `CHAIN_CACHE_FUZZ_SEEDS`; the integrator's 200-seed sweep.
- `laser-show.animation.effects-test/static-chain-test`: `static-chain?` over each rule.
- Kept green: `laser-show.services.open-sweep-test`, both preset memo tests (`frame_service_test.clj:389`, `:432`).
- Probes: NEW scorecard metric `:tick-static-200` (the stress cue with a static `{:angle 30.0}`: expect the chain's bytes gone); a static-rotation variant of the stage probe, `:tick` and the engine stages.

### P4
- `laser-show.animation.frame-test/frame-equals-and-hashes-as-its-vector-test`: E10, over seeded frames with `-0.0`, NaN, ±Inf; `with-meta` keeps the array.
- `laser-show.animation.frame-test/packed-producers-draw-as-before-test`: every preset, text, svg and ILDA fixture, Frame against the P3 tree's vector output recorded first (`frame_packed_golden.edn`), by bits.
- `laser-show.animation.effects-bits-test/effects-bit-for-bit-test` again, now on Frame inputs too (the in-place runner).
- `laser-show.animation.frame-test/stress-tick-reads-no-view-test`: `show-clock/tick!` of the scorecard's 10-laser stress tick (`scorecard_test.clj:456`, `tick-stress`) plus forcing `laser-frames`, `frame/view-reads` unchanged.
- Kept green: the compose tests on `identical?` merging, `effects_pin_test`, the preview and contact sheet tests.
- Probes: scorecard `:tick`, `:tick-pictures-200`, `:tick-stress-10`, `:chain-4fx` (expect 0 B a point after the copy); the stage probe at 50/100/200 (`:tick`; and `:sanitize`, which rises until P5); contact sheets before and after.

### P5
- **Pins first** on the P4 tree: `laser-show.animation.safety-frame-test/packed-clips-as-vectors-test` (`safety-as-before-test`'s zone and frame domain, `safety_as_before_test.clj:384`, `:475`, through Frames, against `frame/->vectors`, by bits) and `laser-show.idn.frame-rules-frame-test/packed-sanitizes-as-vectors-test` (E11–E13, `frame-rules-as-before-test`'s frames that a Frame can hold), and `…/packed-packets-as-vectors-test` (every IDN layout and an `sf` layout, bytes).
- `laser-show.animation.frame-test/engine-path-reads-no-view-test`: the stress tick, then every laser's `projector-frame`, `sanitize-frame` and `write-message!`, `frame/view-reads` unchanged.
- Kept green and unedited: every `safety_test` var (`safety_test.clj:14-276`), `safety-as-before-test`, `frame-rules-as-before-test`, `reference-test`, the `verify-safety-stage` replay.
- Gate as §4 P5.
- Probes: the stage probe `:sanitize` and `:packet` at 200 (expect sanitize about 1.3 → 0.25 ms), with `:limits` on every laser for the zone; scorecard `:projector-frame*`, `:encode`; the live `live-200-lasers-test` (`stress_test.clj:260`) engine cores.

### P6
- `laser-show.docs-test` and `laser-show.comments-test` green; under Q1 (b), the ported tests.

## 9. Out of scope / alternatives considered

**Replace or refactor (rule 12):**
- **Replace** the effect API (`:apply-transducer` → `:point-kernel`/`:frame-op`) in P2: the seam is narrow (`register-effect!` and `make-effect-transducer`, `effects.clj:65-81`, `:371-390`; callers the 6 effect files and the 11 test files in §4 P2), the bit-exact golden passes on the old code first, and effects are no add-on surface (07 F5; the owner's D4(c)). No dual path.
- **Refactor in place** everything else: readers move to accessors (P1) and then get a Frame branch (P4, P5) with today's body kept for non-Frame input; the safety stage's vector paths are untouched.

**Alternatives considered:**
- **A deftype point of five `^double` fields** (frame-copying phase 6 step 1; 07 "considered and not recommended"): 56 B a point, keeps the transducer API, but still an object a point a stage, a transient build, and `vector?`/`nth` shims at every reader; about half of P4's gain at most of P2's cost. Rejected; this is why this plan supersedes that phase.
- **Packed on the engine side only** (07 L2, D4(b)): a pack in front of `guard-safety` would copy every frame and put all the work in the safety stage, with nothing for the tick. Not chosen (D4(c)).
- **A read-only `Object[]` frame deftype** (02 L4): most of the `into []` cost, no point change; moot under P4.
- **`float[]`** (07 D5): changes the bytes the oracle's inputs encode to. Rejected.
- **Folding constant affine XY effects into one matrix** (02 L2): changes per-stage clamps and rounding, so wire bytes. Out.
- **A reused per-laser buffer** (07 L3, D6): the sent frame escapes to the thumbnail, output-watch and the preview. Not until GC logs say so after P4.
- **Running every kernel per point (point-major) on a Frame**, as the vector runner does: one pass over memory, but a megamorphic call site; kernel-major sweeps keep each call site monomorphic. To settle by probe in P4 if `:chain-4fx` time disappoints.
- **Caching group chains over a multi-child merge, and global or calibration chains** (P3): a follow-up once P3's hit rate is known.
- **Out of scope:** 05 F3(b) (normalize a real zone once), 06 F3/F4 (virtual threads, parallel wake), 04 P5 (the UDP send), the REPL-only `Encoder` hint issue (`00-overview.md` § Start here).

## 10. Lanes and merge order

Each phase lands alone; lanes inside a phase fork from its branch after its contract commit (the namespace or interface with docstrings and the pins), and its integrator merges them in this order. P5 is one agent (the safety stage, steps sharing one function); timing probes wait until no lane runs.

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| P1 contract | `packed-frame/accessors` | `animation/frame.clj` (NEW: accessors, `Builder`), `frame_test.clj` | `frame-test` | — |
| P1-out | `packed-frame/accessors-out` | `output/api.clj`, `output/sample_format.clj`, `idn/stream.clj` | `reference-test`, `sample-format-test`, the add-on tests | P1 contract |
| P1-render | `packed-frame/accessors-render` | `views/components/preview.clj`, `animation/fit_guard.clj`, `routing/compose.clj`, `animation/frames.clj`, `animation/ilda.clj`, `services/offline_render.clj`, `views/dialogs/ilda_export.clj`, `dev/laser_show/output_watch.clj`, `test_support/contact_sheet.clj` | `fit-guard-test`, `compose-test`, `preview-test`, `ilda-test` | P1-out |
| P2 contract | `packed-frame/kernels` | the golden commit; `effects.clj` (`PointKernel`, registry keys, runner, fallback, clamp kernels), `test_support/points.clj` | `effects-bits-test`, `effects-test`, `effects-pin-test` | — |
| P2-colour | `packed-frame/kernels-colour` | `effects/color.clj`, `effects/intensity.clj` | their `effects-bits-test` groups, `effects-pin-test` | P2 contract |
| P2-shape | `packed-frame/kernels-shape` | `effects/shape.clj`, `effects/points.clj`, `effects/zone.clj`, `animation/warp.clj` | `shape-test`, `points-test`, their groups | P2 contract |
| P2-calibration | `packed-frame/kernels-calibration` | `effects/calibration.clj`, `backend/multi_engine.clj`'s `run-chain` (Q2 (a) only) | `calibration-chains-bit-for-bit-test`, `multi-engine-test`, `calibration-dark-test`, the TLC run | P2-colour, P2-shape |
| P3 | `packed-frame/chain-cache` | `effects.clj` (`static-chain?`, `chain-run`, `replay-reports!`), `services/frame_service.clj`, `services/show_clock.clj`, `services/offline_render.clj`, `animation/show_time.clj` docstring | `frame-service-test` chain-cache vars, `chain-cache-walk-test` (default seed) | — |
| P4 contract | `packed-frame/frame` | `animation/frame.clj` (`Frame`, view, counter), the runner's Frame path in `effects.clj`, `frame_packed_golden.edn` recorded first | `frame-test`, `effects-bits-test` | — |
| P4-producers | `packed-frame/frame-producers` | `generators.clj`, `abstraction.clj`, `text.clj`, `fonts.clj`, `svg.clj`, `strokes.clj`, `ilda.clj`, `ilda_store.clj` | `packed-producers-draw-as-before-test`, `effects-pin-test` | P4 contract |
| P4-joins | `packed-frame/frame-joins` | `frames.clj`, `compose.clj`, `fit_guard.clj`, `point_budget.clj`, `frame_service.clj`'s joins | `compose-test`, `fit-guard-test`, `point-budget-test` | P4-producers |
| P5 | `packed-frame/engine` | `frame_rules.clj`, `safety.clj`, `idn/stream.clj`, `output/api.clj`, `output/sample_format.clj` | §8 P5's pins, `safety-test`, `safety-as-before-test`, `frame-rules-as-before-test`, `reference-test` | — (one agent) |
| P6 | `packed-frame/docs` | `AGENTS.md`, `types.clj`, `docs/OUTPUT_DRIVERS.md`, and under Q1 (b) the tests | `docs-test`, `comments-test` | — |

**Before each land,** the integrator runs the gate once on the merged tree (`integrate` skill), plus: P2, P5 the safety gate; P3 the 200-seed `CHAIN_CACHE_FUZZ_SEEDS=200` sweep; P4, P5 the timing probes alone on the machine and contact sheets.

## 11. Questions for the owner

Only decisions the review's answers (D1–D5, 2026-12-19) don't already settle.

- **Q1. Keep a frame's "looks like a list of points" view, or delete it** (07 D3). After P4 a frame is a packed block of numbers, not a list of `[x y r g b]` points. The view lets tests and the REPL still treat it as one (`(first frame)`, `(nth frame 3)`, printing), at the price of a slow path that hot code could slip onto. Nothing on stage changes either way.
  - (a) ★ **Keep it, guarded:** the counter test (§8 P4, P5) fails if the show clock or an engine ever reads a point through it. Costs nothing more; about 53 test files that read points by `nth`/`first` and 65 with point literals (07's counts) keep working. Why ★: the guard catches the risk, and porting the tests buys no light or speed.
  - (b) **Delete it:** port those tests to `frame/point`/`frame/->vectors`, and every `seq`/`empty?` on a frame in `src/` to `frame/n`. Costs about M more in P6; a hot-path slip becomes a compile error instead of a test failure.
  - Blocks: P6 only. P1–P5 build the view either way.
- **Q2. Identity shortcuts on each laser's calibration chain** (02 F6, 07 Q1). When a laser's calibration effect sits at its do-nothing setting (Axis Transform with no flag, curves straight, Corner Pin at its corners), or every effect in the chain does, P2 can hand the frame on untouched instead of rebuilding it. That chain runs inside the safety stage, which your D2(a) didn't cover. Every new laser's default chain is like this, so it is a 7.5 KB rebuild a laser-frame today, 69.5 KB with Axis Transform at rest (07 F2, counted).
  - (a) **Item and cue chains only:** calibration keeps a pass for every enabled effect and always a new frame. Costs a NEW `:shortcuts? false` from `run-chain` (`multi_engine.clj:121-127`) and keeps the per-laser rebuild.
  - (b) ★ **Calibration too.** On the calibration path every shortcut is bit-identical: the calibration effects at rest only clamp, as they do today (E5; `at-rest`, `calibration.clj:93-95`; identity curves, `:46-47`), so no number changes, no point lights or moves differently, and the wire bytes can't differ; only the frame object is the input's. P2 carries the safety gate anyway (TLC, reviewers, scorecard, `Safety-reviewed:`), and `calibration-chains-bit-for-bit-test` pins it. Why ★: the gain is on every real rig and the risk is nil by construction.
  - What *can* differ is on item and cue chains, already approved (the review's Phase 1 item 5): rotation or translate at 0 keep a `-0.0` they turn into `+0.0` today, and rotation at 0 keeps an `##Inf` coordinate's partner where today it becomes NaN (E6). The safety zone and the sanitizer drop every such non-finite point either way, and every encoder writes `-0.0` and `0.0` as the same code (`output_config.clj:56-78`, `sample_format.clj:36-44`), so wire bytes don't change; the one reader not proven is the fit guard's thinning of an over-budget frame holding a non-finite point (`fit_guard.clj:70-80`), which `effects-bits-test` covers with such a frame through `laser-frame`.
  - Blocks: only P2-calibration's lane (§10); the golden, the runner and the other lanes start now.

Reply all ★, or name the ids you'd change.
