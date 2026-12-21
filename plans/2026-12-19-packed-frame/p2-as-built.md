# P2 as built: point kernels and frame-ops, fused, on vectors

**Branch:** `packed-frame/kernels` (from `packed-frame/plan` at `a90b103b`). One lane: the P2 contract, P2-colour, P2-shape and (after the owner's Q2 (b)) P2-calibration.

## Commits

| Commit | What |
|---|---|
| `af8a7e2d` | The pin, on the unchanged code: `laser-show.animation.effects-bits-test` (`effects-bit-for-bit-test`, `calibration-chains-bit-for-bit-test`) and `test/laser_show/animation/effects_bits.edn`, written by `record-golden!` |
| `3f3af2d6` | `:point-kernel` (with `:touches`) and `:frame-op` replace `:apply-transducer`; `PointKernel`; `make-effect-stage`; the fused runner, the one-by-one fallback, `clamp-xy-kernel`/`clamp-rgb-kernel`, `run-kernel`; every effect in color, intensity, shape, points, zone, calibration and `warp/point-kernel` ported; tests ported; `test_support/points.clj` `run-factory`/`run-effect`. Golden unchanged, bit for bit |
| `a36a35d1` | Identity shortcuts (E6), item, cue and calibration chains alike (Q2 (b)); the golden lines that move, listed in the message |
| `bfeacf28` | verify-safety-stage SKILL.md names `make-effect-stage`, and says calibration may hand on the composed frame itself |
| `3c5c0dce` | verify-safety-stage `Sync:` `0178d0de` → `a36a35d1` |
| `fb34d57d` | deslop |

Every commit that changes `src/` carries `Safety-reviewed:`.

## Tests and results

- Red first: `no-op-stages-return-their-input-test` failed 4 times (rotation and translate, each clamp-after) before `a36a35d1`, green after. The contract tests (`register-effect-takes-one-of-kernel-or-op-test`, `fused-run-makes-one-point-a-point-test` (E2, E5), `rgb-run-never-reads-xy-test` (E3), `a-throw-reruns-one-by-one-from-the-input-test` (E4)) came with the new API in `3f3af2d6`. They couldn't run red first: the old API had no kernels.
- Focused, last run on `fb34d57d`: effects-bits, effects-pin, effects, effects/{points,shape,intensity,calibration}, effects-coverage, registry-property, warp, multi-engine, calibration-dark, frame-service, registries-handlers, subs, rig-shows, comments, or-defaults, docs. 318 tests, 0 failures.
- kondo `src test scripts` at warning: 0. `clj -M:mac-arm:reflection`: passes at the baseline.
- `clj -M:tlc .agents/skills/verify-safety-stage`: exit 0, every row as recorded, before and after the SKILL.md edit. Outcome **in sync**: no step of the model changed, so I made no break check. `replay.clj` prints what the SKILL says for FS1 to FS5.
- Contact sheets: `debug-output/p2-sheets/sheets.clj` (the main checkout's tick-cost script, phase from `sheet.phase`). The starter and item-zones shows, every cue, 17 beats, made before `3f3af2d6` (`before/`) and on `a36a35d1` (`after/`). All 28 PNG and EDN files are byte-identical.

## The golden lines that moved (a36a35d1)

- `[:effect :rotation nil]`, `[:effect :translate nil]`, `[:chain :no-op-items]`, `[:chain-staged :no-op-items]`, `[:chain :deferred-rotation]`, `[:chain-staged :deferred-rotation]`, and in effects_pin.edn `[:rotation nil]` and `[:translate nil]`. Every bit that differs is either -0.0 kept (it became +0.0) or an infinite coordinate's partner kept (it became NaN). On the odd-point frame, rotation at 0 no longer reads x, so it no longer throws on `:x`.
- `[:laser-frame :rotation-0]`: the plan named the fit guard's thinning as the one reader not proven. It thins an over-budget frame holding `[Inf 0.2]` differently from one holding `[Inf NaN]`. The fit record is identical, but different points survive: 3582 finite points of 3602 against 3586, starting at point 9. **Accepted by the integrator** (fix round): every survivor is original content, and the sanitizer drops the non-finite points. Calibration lines are unchanged.

## Deviations from the plan

- Frame-ops build vectors (`into`, `reveal`, `fit-guard/thin`), not `frame/builder`: P1's `laser-show.animation.frame` isn't on this branch.
- set-hue keeps its unused `_h` read (02 F7 not done). Dropping it changed four golden groups: it is what throws on an infinite colour, which `infinite-colours-fail-as-they-did-test` pins.
- An `:rgb` run reads x and y leniently. A coordinate that isn't a number becomes a NaN with a private payload, and `effects/at` throws a ClassCastException on it only when a parameter reads the point (`number-read`). So a colour stage on `[:x nil …]` still fails exactly when it did. `at`'s pt arity is gone, along with `map-points` and their tests, and `decimate-passes-reduced-on-test` (a frame-op has no early stop).
- A written channel whose bits didn't change keeps the input's object, and an unchanged point stays as it came. So a Long or a Float passes through where an always-writing effect boxed a Double, and a point with 6 elements stays 6. The golden now shows these (`:odd-type*` groups, `54c9b39f`). Every value, read as a double from the first five, is the same.
- **Corrected:** this note said Blackout reading r g b strictly was "dark or dropped either way". It wasn't: an enabled Blackout over a frame with one point whose colour isn't a number threw, was skipped for the whole frame, and left the other points lit (fail open). Fixed in `6698319f` (see the fix round below).
- An item, cue or calibration chain whose every stage is at rest now hands on its input frame itself. So compose's `identical?` merge (`routing/compose.clj`) can join two keys' pictures, as it already did for items with no effects at all.
- A kernel from a frame-op whose def has no `:touches` runs as `:all`.
- Under Q2 (b), `multi_engine.clj`'s `run-chain` needed no change: there is no `:shortcuts?` option at all.

## Left for the integrator

- The scorecard (`:chain-4fx`, `:calibration`, `:projector-frame`) and the NEW metrics `:chain-3fx-identity` and `:calibration-default`, which aren't added. The quiet-machine timing probe, the stress stage probe, and the safety gate's reviewer lenses. None of these ran here, so every speed claim is *unverified*.

## Fix round (after the five safety-review lenses on `1f55ad3f`; merged master `9219132c`)

| Commit | What |
|---|---|
| `22bbc7f7` | The golden gains frames whose colours are nil, text or keywords, and lit points with a nil after a lit channel. It also gains Long, Float and 6-element points, every choice and boolean parameter (Trace Fade's shape, direction and time unit, Reveal `:stroke`, Clip `:outside`, Scale `:uniform?`, the Axis Transform flags, Blackout on), Reveal and Clip at blank-every-lit, and the calibration chains over the odd frames. It is **recorded on master `057cf760`** (the transducer effects with P1's readers) from a `git archive` scratch copy, so it was red on this branch on purpose |
| `6698319f` | **Must-fix.** `:touches :rgb-write` and `kernel/dark?`. A run reads a channel strictly only if a kernel reads it before an `:rgb-write` kernel has set it. Blackout, Set Color, Reveal and Clip are `:rgb-write`. The `:odd-colour`, `[:chain :group-and-disabled]` and `[:chain :pin-then-colour]` groups match the transducers' record. `enabled-blackout-darkens-points-whose-colour-is-no-number-test` was red before the fix |
| `54c9b39f` | Accepts the `:odd-type*` groups and the at-rest groups from a36a35d1. Every moved case was compared with the old record: every one differs only by Long/Float/6-element pass-through, or by -0.0 and an infinite coordinate's partner kept (rotation at 0 reading no x), or it is the accepted laser-frame thinning |
| `392c6fb4` | Structure (a)(b)(d). NEW `laser-show.animation.kernel` holds `PointKernel`, `set-xy!` (takes `clamp?`), `set-rgb!` (clamps), `dark?` and `number-read`. warp requires it, not effects. `t/bound-xy` and the `t/blanked-rgb?` macro are in types, `update-point-xy` and `blanked?` are built from them, and the boxes are `t/unit-box`'s. `t/blanked?` reads as before because the macro short-circuits |
| `5ac4ed47` | (c) A `:point-kernel` factory gives nil or a PointKernel; a `:frame-op` factory gives nil, a PointKernel or a fn. Any other return is reported and the stage skipped. The `:touches` default is set once at registration. Smart scale is a frame-op, so Scale is registered `:frame-op`. `a-point-kernel-factory-must-return-a-kernel-test` was red first |
| `99036171` | (e) and the concurrency nit, in docstrings |
| `fb45ebaa` | `at` is no stricter than before for a plain-fn resolver: it gets nil for a channel that isn't a number (`kernel/value-read`; the transducers passed the raw `:x`). An `IFn$DDLD` resolver still throws, as `(double (pt X))` did. `a-resolver-that-ignores-x-reads-no-point-test` was red first. Left: a point whose real x is a NaN with exactly `kernel/no-number-bits` is read as "not a number" |
| `b212b145` | callgraph: `:keep` entries for `kernel/PointKernel` and `kernel/run`; `t/update-point-rgb` deleted |
| `8fbb83f2` | The kernel-contract tests moved to `laser-show.animation.effects-kernel-test`. The no-op test now also checks what `make-effect-stage` returns at rest |
| `8aaacf36`, `8bfabf44`, `6c4d3474` | SKILL Covers lists `kernel.clj` and the rejected factory; deslop; Sync → `8bfabf44` |

Results on `6c4d3474`: 24 focused namespaces, 348 tests, 0 failures. kondo `src test scripts`: no warnings. Reflection check passes at the baseline. `clojure -X:callgraph callgraph-test/run`: 16 tests, 0 failures. `clj -M:tlc .agents/skills/verify-safety-stage`: exit 0, every row as recorded; outcome in sync, no step moved. Contact sheets on `8fbb83f2` (`debug-output/p2-sheets/after-fix/`): all 28 files byte-identical to `before/`.

Not done: `frame.clj`'s private `box` and the runner's are now the same three lines over `t/unit-box`; a shared `t/box` would need `frame.clj`, which this lane doesn't own.

## Performance round (from `c670b121`, the integrator's `:chain-3fx-identity` metric)

| Commit | What |
|---|---|
| `6ff4be8a` | **The per-point Double.** A void method whose body ends in a primitive boxes it. Every PointKernel's `run` ended in an `aset` (through `set-xy!`/`set-rgb!`), and so did `read-point!`, so each kernel call and each point read made a Double that was thrown away (24 B; found with clj-async-profiler's `:alloc` and bytes-per-call probes in a REPL run with `-XX:-DoEscapeAnalysis`). Those now end in `nil`. Also fixed: `number-read`'s `(if bad (throw …) v)` boxed `v`; `run-stages`/`chain-stages` were lazy (`split-with`, `keep`) and are now index loops; `run-kernels`' two `double[5]` come from a per-thread `ThreadLocal`. The baselines it beats are lowered, `:chain-3fx-identity` is added, and `scorecard.edn`'s header says so |
| `0a2aeb81`, `6b870125` | **Should-fix.** `read-point!` cast every point to `Indexed`, so one map point made an enabled Blackout fail open. Points are now read as the transducers read them: `.nth` for Indexed, a call for any other IFn, nil where a kept channel is missing (`value-at`). The new groups `:odd-shape`, `:odd-shape-chain` and `:odd-shape-blackout` (map points; 1-, 2- and 3-element points) are recorded on master. Map-frame lines match master's. The short-point lines are re-recorded: Blackout, alone or after Rotation/Translate (`[:rot :bo]`, `[:tr :bo]`, `[:tr :bo :rot]`), no longer throws on 2- and 3-element points, which are dark either way. On the 1-element point master's Blackout threw and was skipped for the frame, and it now darkens every point |
| `76ab79a3` | The `:rgb-write` contract (reads r g b only through `dark?`, then throws or sets all three) in `register-effect!`'s docstring, asserted by `an-rgb-write-kernel-throws-or-sets-every-colour-test` |
| `c312b820` | verify-safety-stage Sync → `76ab79a3` (TLC exit 0, every row as recorded, no step moved) |

Scorecard (bytes per call, macOS arm64, escape analysis off): every metric is at or under its baseline. The one exception is `:tick-ilda` (45,758 against 45,290), which master's own code also measures at 45,758 (`057cf760`; the metric runs no effect). Golden and contact sheets (`debug-output/p2-sheets/after-perf/`, 28 files) are identical. Focused namespaces on `c312b820`: 350 tests, 0 failures. kondo, reflection and callgraph-test are clean.

## CPU round (from `caf07325`; the integrator's stage probe: tick 6.5 ms against master's 3.15)

| Commit | What |
|---|---|
| `3ce18e53` | A point used to go through about a dozen var calls. Now `t/clamp-unit`, `t/bound-xy` (a comparison chain, bit for bit Math/clamp's) and `kernel/number-read` are inline. A run is a per-thread `KernelRun` that the vector's own reduce feeds: macros read a 5-element vector's channels from its array, the first three kernels sit in fields, and the boxing is done by macros. A point that isn't a 5-element vector takes the old general path. Goldens, scorecard and contact sheets are unchanged |
| `c868c482` | Lens, Scanner Geometry and Grid Warp move each point as subdivide hands it on, in one pass. Axis Transform gets one kernel per flag set. `[:odd-type :lens]` and `[:odd-type :scanner-geometry]` are master's record again |
| `09c6950e` | verify-safety-stage Sync → `c868c482` (TLC exit 0, every row as recorded) |

Stage probe (`clj -M:mac-arm:test-timing stage-times-at-200-lasers-test`, Apple M1, every run "Machine: … no other busy JVM", waited for quiet), show clock tick median:

| Code | Runs |
|---|---|
| master `057cf760` | 3.15, 3.17, 3.13, 3.16, 3.19, 3.20, 3.10 |
| `caf07325` (integrator) | 6.59, 6.50 |
| `c868c482` | 3.30, 3.31, 3.31, 3.51 (load 3.9), 3.65 (load 3.1), 3.31 |

**Not at parity: about +0.15 ms (≈ 5%) on this probe.** Per point, alone over 200 frames of 500 points (default JVM flags, back to back with master):

| Chain | branch ns/pt | master ns/pt |
|---|---|---|
| Rotation (sine) | 25.0-25.3 | 24.1-25.6 |
| default calibration (at rest) | 10.0-12.5 | 15.0-15.2 |
| RGB Curves | 18.9-20.0 | 35.2-35.4 |
| Axis Transform, mirror X | 23.3 | 23.1 |
| Axis Transform, every flag | 24.7 | 25.6 |
| Corner Pin | 28.5 | 28.5 |
| Lens | 67.1 | 67.0 |
| Scanner Geometry | 64.7-68.0 | 63.4-67.9 |
| Grid Warp | 89.4-90.2 | 85.5-85.7 |
| Intensity (in a mixed run) | 35.9 | 45.1 |
| four effects (in a mixed run) | 91 | 140 |

Tried and dropped, with no gain or a loss on the tick harness:
- an inner kernel loop rather than hoisted fields;
- specialising the runner per read plan;
- a manual chunk loop, inline or calling a monomorphic step;
- a local scratch array;
- a three-pass kernel-major sweep;
- dropping the identity compare, the colour zeroing, the 0/1 box sharing or the count check.

What is left is the scratch-array round trip and the compare/boxing work on every point.
