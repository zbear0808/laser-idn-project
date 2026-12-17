---
name: verify-safety-stage
description: Model-check the safety stage's fail-dark promises with TLC - a projector's frame goes through its calibration, then its safety zone (guard-safety, safety/normalize, safety/apply-safety), then the frame sanitizer before any driver; light only inside a zone that parsed, dark from the first frame when the zone can't be read or the calibration names an unknown effect, the safety zone the last stage before the sanitizer, and an error status whenever the output is forced dark. Use before changing or reviewing src/laser_show/backend/multi_engine.clj (projector-frame, guard-safety, apply-projector-effects, report-skips!), src/laser_show/animation/safety.clj, src/laser_show/idn/frame_rules.clj, apply-effect-chain in src/laser_show/animation/effects.clj, the test pattern, send-provided! in streaming_engine.clj or projector-status in output_runtime.clj; when a safety, test-pattern or unknown-calibration test fails; or when asked whether a zone edit, a stage order or a failure path can let light through or leave the status wrong.
---

# Verify the safety stage

One TLA+ model, `SafetyStage.tla`, of how one projector's frame is made and checked, across the threads that touch it: the event thread that edits the app state (the zone, the calibration chain, what the laser draws), the show clock's tick that publishes a snapshot of it, and the projector's streaming thread, whose frame provider reads the newest snapshot and builds the frame through calibration, the safety zone and the sanitizer before the driver's `:send-frame!`. The status is `laser-show.backend.output-runtime/projector-status` over the output-errors map the stages write, merged by `laser-show.backend.output-runtime/status-errors` with `laser-show.backend.multi-engine/config-errors` of the app state at the poll (the zone and chain as they are now, not as the last snapshot had them). TLC tries every order of those steps over every starting state in the bounds. Read `docs/FORMAL_VERIFICATION.md` first if you have never used a model here.

The model doesn't check the safety stage's geometry (Liang–Barsky clipping, blocked areas, `edge-dwell`): its tests do, over the real fns. It checks the stage's wiring: which zone and chain a frame uses, the order of the stages, every way the stage can fail, and what the status says. A point is one of five positions: `c` (the centre, allowed in every zone that parses), `b` (inside the limit, in the blocked area of the `blocked` zone), `o` (outside the `limit` and `blocked` zones' limit), `e` (on the limit's edge, where the test pattern's outline lies, allowed in every zone that parses) and `n` (a point with a NaN, allowed nowhere). The `known` calibration effect moves `c` to `o`, so a calibration applied after the zone would light `o`.

## Run it

```sh
clj -M:tlc .agents/skills/verify-safety-stage
```

About 3 s on an Apple-silicon Mac: 238,392 states, and a rerun for each break. Run it from the repo root. The runner compares each invariant's result with its Recorded cell below, prints `as recorded` or `CHANGED (recorded: …)` on each row, and a trace id beside each break. Its exit code:

- **0**: every invariant holds, as recorded.
- **1**: at least one breaks, and every result is as recorded: only the known findings. Today it is 0: FS1 to FS4 are fixed.
- **3**: a result differs from its Recorded cell, or an invariant has no row. This is the one to read.
- **2**: a tool error (a parse error, a TLC crash, a cut-off trace, an unknown sync commit, a bad jar).

## Does my change touch the model?

The model never reads `src/`. The runner's last line lists every covered file changed since the sync commit. For each change, find the steps it touches in the step table and check it against the seven triggers in `docs/FORMAL_VERIFICATION.md`. In this code a change touches the model when it:

- moves, adds or removes a read of the snapshot (`laser-show.animation.show-time/latest` in the frame provider, `:engine-inputs`, `:composed`) or of app state in `laser-show.services.show-clock/tick!`;
- changes the order of the stages in `laser-show.backend.multi-engine/guard-safety` (normalize, the frame fn, `fill`, `laser-show.animation.safety/apply-safety`) or in `laser-show.backend.streaming-engine/send-provided!` (`laser-show.idn.frame-rules/sanitize-frame`, `prepare`, `:send-frame!`), or adds a stage that changes points after `apply-safety`;
- changes a branch of `laser-show.backend.multi-engine/projector-frame` (E-STOP with a pattern, Identify's dark flash, the test pattern, a playing show, nothing composed) or of `laser-show.backend.multi-engine/test-pattern-frame`;
- changes what fails and how: what `laser-show.animation.safety/normalize` throws on, `guard-safety`'s catch, `laser-show.animation.effects/apply-effect-chain`'s `[]` for an unknown effect and its one-by-one fallback, `laser-show.backend.multi-engine/apply-projector-effects`'s `(seq items)` and catch, a brightness that isn't finite;
- changes an output-errors key the stage reports or clears (`[:safety id]`, `[:projector-effects id]`, `[:calibration id]`, `[:effect instance]`), `laser-show.backend.multi-engine/report-skips!`, `laser-show.backend.multi-engine/unknown-calibration`, which keys `laser-show.backend.output-runtime/projector-status` reads as an error, or what `laser-show.backend.multi-engine/config-errors` and `laser-show.backend.output-runtime/status-errors` derive from the settings.

It doesn't when it changes only the geometry inside `apply-safety` or `cut-frame`, a limit's value (`edge-dwell`, the brightness ceiling), log text or a status's words, stats, or the fit record. Then move the sync commit and nothing else. A change to a limit's value is the owner's (AGENTS.md § Safety Stage) whether or not the model moves.

## The step table

`EditZone`, `EditChain` and `EditDraw` are one handler's write of app state; `Tick` is one tick's read of state and its publish; every other action is one step of the streaming thread. The frame provider's own stages (`NoFrame` to `PatternThroughSafety`) are one action each: they read only the snapshot the thread holds, and their output-errors writes are seen only by the status poll, whose invariants are checked between frames (`pc = "provider"`), so no order of another thread's steps inside them can change a result.

| Action | Step in the code | Covers |
|---|---|---|
| `EditZone` | an event handler writes `[:projectors id :safety]`: a zone that parses (nil, the default, a limit, a limit with a blocked area) or one `laser-show.animation.safety/normalize` throws on (a key other than `:limit` and `:blocked`; a malformed one: a rect without four finite numbers, no width or height, not a map) | P1, P2a |
| `EditChain` | an event handler writes `[:chains :projector-effects id :items]`: two slots, the first none, a known effect, an unknown effect id, an effect that throws per point, or the unknown one disabled; the second none or known | P2b, P4 |
| `EditDraw` | what the laser draws changes: the show stops or plays or composes nothing, Calibrate or Identify starts, E-STOP or Identify's dark flash, a brightness that isn't a finite number | P2, P4 |
| `Tick` | `laser-show.services.show-clock/tick!` reads `laser-show.state.core/get-raw-state` once and publishes its snapshot (`laser-show.animation.show-time/publish!`) with `:engine-inputs` (`laser-show.backend.multi-engine/engine-inputs`) and `:composed` from that one state | P1 |
| `ReadLatest` | `laser-show.backend.multi-engine/create-projector-frame-provider`'s provider reads `laser-show.animation.show-time/latest`, once per frame (`src/laser_show/backend/multi_engine.clj:258`) | P1 |
| `NoFrame` | `laser-show.backend.multi-engine/projector-frame` returns nil: no snapshot yet, the laser not in `:projectors`, the show not playing, or `laser-show.backend.multi-engine/show-frame` with nothing composed (`(if guarded …)`); no stage runs, and `undrawn` clears what the last drawn frame reported, `[:safety id]`, `[:projector-effects id]` and `[:calibration id]` (`src/laser_show/backend/multi_engine.clj:180-186`, `:210`, `:215`, `:244`) | P2, P4 |
| `PatternDark` | `projector-frame`'s `(and pattern (:estop? inputs))`: `[]`, with no stage run, and `undrawn` clears the same three keys (`src/laser_show/backend/multi_engine.clj:211`) | P4 |
| `ZoneUnreadable` | `laser-show.backend.multi-engine/guard-safety`'s `laser-show.animation.safety/normalize` throws, its catch reports `[:safety id]` and the frame is `[]`; the frame fn (calibration) never runs (`src/laser_show/backend/multi_engine.clj:143-152`) | P1, P2a, P4a |
| `PatternThrows` | `laser-show.backend.multi-engine/test-pattern-frame` under a brightness `engine-inputs` read as nil: `laser-show.animation.test-pattern/content-layer` throws inside `guard-safety`, which reports `[:safety id]` and gives `[]` | P2, P4a |
| `ShowThroughSafety` | `laser-show.backend.multi-engine/show-frame` through `guard-safety`: the composed frame through `laser-show.backend.multi-engine/apply-projector-effects` (`laser-show.animation.effects/apply-effect-chain`: `[]` with an enabled unknown id; a throwing effect skipped one by one, inside `run-chain`'s catch; then `laser-show.backend.multi-engine/report-skips!` outside it, on an empty chain too, which clears `[:projector-effects id]` and `[:calibration id]` when nothing is unknown or skipped), then `fill`, then `laser-show.animation.safety/apply-safety` with the zone `normalize` read, then `ok!` of `[:safety id]` | P1, P2b, P3, P4 |
| `PatternThroughSafety` | `laser-show.backend.multi-engine/test-pattern-frame` through `guard-safety`: `content-layer` through `apply-projector-effects`; `[]` when `unknown-calibration` finds an enabled unknown effect, the outline too; else concatenated with `laser-show.animation.test-pattern/safety-layer` of the zone, which no calibration touches (`src/laser_show/backend/multi_engine.clj:165-176`); then `fill`, `apply-safety` and `ok!` of `[:safety id]` | P1, P2b, P3, P4 |
| `SendSanitized` | `laser-show.backend.streaming-engine/send-provided!`: `laser-show.idn.frame-rules/sanitize-frame` of the frame (`[]` for nil), cut to the driver's limit, which drops the points with a NaN and adds only dark ones; `prepare` keeps or drops it whole; then the driver's `:send-frame!` (`src/laser_show/backend/streaming_engine.clj:349-354`) | P1, P3 |

## The invariants

| Invariant | Property | Recorded | Says | Finding, and the harm |
|---|---|---|---|---|
| `LitOnlyInsideZone` | P1 | holds | A point is lit on the wire only if the zone of the snapshot the frame came from parsed and the point is inside its limit and outside every blocked area (a point with a NaN is inside nothing) | light where the zone forbids it: an audience or a mirror hit |
| `DarkWhenZoneUnreadable` | P2a | holds | A frame made from a snapshot whose zone `normalize` can't read is dark, from the first frame on | a zone that fails open lights the whole range |
| `DarkWhenCalibrationUnknown` | P2b | holds | A frame made while the calibration chain has an enabled effect this build doesn't have is dark | FS1, fixed by `55bf9167`: the test pattern's outline stayed lit under "…so it stays dark"; `test-pattern-frame` now gives `[]` when `unknown-calibration` finds one |
| `ShowDarkWhenCalibrationUnknown` | P2b, a show | holds | The same, for a show's frame | an uncalibrated show drawn where the calibration would have moved it |
| `SafetyLastThenSanitized` | P3 | holds | Every frame a driver gets went through `sanitize-frame` last, and a lit one through `apply-safety` just before it: nothing that changes points runs between them | a stage after the zone (a repeat, a calibration) moves light out of it |
| `ErrorWhenForcedDark` | P4a | holds | Between frames, when the last frame was forced dark by an unreadable zone, an unknown calibration effect or a bad brightness, the projector's status is an error | the operator sees a working laser that shows nothing |
| `OkOnlyWithoutCause` | P4b | holds | Between frames, the status is OK only when the laser's settings now have neither an unreadable zone nor an enabled unknown calibration effect, and the last frame wasn't forced dark | FS2, fixed by `55bf9167`: the status read only what a drawn frame reported, so a laser that drew nothing read OK until the show began, then went dark; `status-errors` now adds `config-errors` of the settings |
| `ErrorOnlyWithCause` | P4c | holds | Between frames, the status is an error only when the settings now have a cause or the last frame's snapshot had one | FS4, fixed by `a632dc42`: `[:safety id]` was cleared only by a frame through `guard-safety`, so once the laser stopped drawing (Calibrate stopped after a bad brightness, or a show stopped and its unreadable zone then fixed) the status stayed "Safety error: output off" with nothing wrong; a frame drawn without `guard-safety` (`NoFrame`, `PatternDark`) now clears it, and `config-errors` still reports a zone the settings can't read. With two edits the same broke for `[:projector-effects id]` (a show with an unknown effect, the chain emptied and the show stopped: 10 steps, trace 60aad368), so `undrawn` clears that key and `[:calibration id]` too. FS3, the same for `[:projector-effects id]` after the chain was emptied, was fixed by `55bf9167`: `report-skips!` runs on an empty chain too |

The findings replay against the real code: `replay.clj` builds each snapshot by hand, runs `laser-show.backend.multi-engine/projector-frame` and `sanitize-frame` on it, and prints the lit points and `projector-status` over `status-errors` of the matching app state:

```sh
clj -M:mac-arm .agents/skills/verify-safety-stage/replay.clj
```

(use your platform's alias; about 4 s). At the sync commit it prints, for the fixed FS1, 0 lit points under the unknown-effect error; for FS2, that error, and the safety error for a zone with a `:foo` key, while nothing plays; for FS3, 2 lit points and `{:state :streaming}` once the chain is emptied, as when it's disabled. For the fixed FS4, `{:state :streaming}` once Calibrate stops after a bad brightness, once a show with an unreadable zone stops and the zone is fixed, and once a show with an unknown effect stops and its chain is emptied.

Sync: `55bf9167` (move it only after confirming the model describes the code at the new commit, in a commit of its own)

Covers: `src/laser_show/backend/multi_engine.clj`, `src/laser_show/animation/safety.clj` (normalize and apply-safety), `src/laser_show/idn/frame_rules.clj`,
  `src/laser_show/animation/effects.clj` (make-effect-transducer and apply-effect-chain), `src/laser_show/animation/test_pattern.clj`,
  `src/laser_show/backend/streaming_engine.clj` (send-provided!), `src/laser_show/backend/output_runtime.clj` (projector-status and status-errors),
  `src/laser_show/services/show_clock.clj` (tick!), `src/laser_show/backend/output_errors.clj`

Bounds: one projector; six zones (nil, the default, a limit, a limit with a blocked area, one with an unknown key, one malformed); ten calibration chains (two slots as in `EditChain`); five things to draw (nothing, a show, the test pattern, the pattern dark, the pattern with a bad brightness); every starting combination of the three; two ticks, two frames, one live edit of any of the three, at any point between or inside them. With two edits (`MaxEdits = 2`, 417,076 states, 25 s) every result is the same.

Left out, and what would need each:
- The geometry of `apply-safety` and `cut-frame`: clipping, blocked areas, `edge-dwell`'s dark holds, and the brightness clamp's values. Their tests check the real fns over every case; this model trusts that `apply-safety` lights only allowed points and `sanitize-frame` adds only dark ones.
- The dark latch (`laser-show.backend.dark-latch`, the provider's `latched-frame`), a stale snapshot (the provider's "Show clock stalled", `[:provider id]`) and a provider that throws: each gives a dark frame and none is a safety-stage cause.
- The dark tail's and recovery's `[]` (`laser-show.backend.streaming-engine/send-dark-tail!`, `recover!`), which go to `:send-frame!` without `sanitize-frame`: they are empty. The output lifecycle model (`verify-output-lifecycle`) covers when they go.
- A whole chain that throws: `apply-projector-effects`'s catch returns the frame uncalibrated and reports `[:projector-effects id]`; the zone still clips it. Groups of effects, and effects that only change colour.
- The frame already sent, and a buffered driver's queue, when a narrowing zone edit lands: the model checks each frame against the zone of its own snapshot; a frame in flight, or queued in a DAC, draws for up to one frame interval (a queue's lead) after the edit is published.
- Which zone edits are allowed: `laser-show.events.safety-guard` refuses widening and locked edits before they reach state. The model lets any edit through.
- `[:engine id]`, a stuck driver, and a driver's own `:status`, which `projector-status` also reads; a projector with no engine yet, whose status is `:starting` or its open failure, not `status-errors`.
- Identify's dark flash (`:identify-off`): `[]` with no stage run, keeping what the last flash reported, so a flash that failed reads as an error until the next lit flash, at most 250 ms on, redraws through `guard-safety`, or Identify ends; clearing it would read OK half the time while a bad brightness keeps every flash dark. The model's draws have no flash timing.
- A calibration chain that isn't a chain (`[{:type :group :items 5}]`): `config-errors` reports `[:projector-effects id]` for it instead of throwing on the status poll; on a frame, `run-chain`'s catch or `guard-safety`'s covers its throw.
- `report-skips!` throwing: since `55bf9167` it runs outside `run-chain`'s catch, so its throw reaches `guard-safety`'s catch and the frame is dark with `[:safety id]`, a cause the model doesn't draw.
- The status poll's two reads: `status` reads output-errors' snapshot, then the app state; the model reads both at one point between frames.

## A red result: a bug, or the model?

A trace is a list of steps in the table's words. Replay it before you call it either: build the snapshot each `Tick` would publish (`replay.clj`'s `snapshot` shows the keys `projector-frame` reads), call `laser-show.backend.multi-engine/projector-frame` and `laser-show.idn.frame-rules/sanitize-frame` on it, and read `laser-show.backend.output-runtime/projector-status` over `laser-show.backend.output-errors/snapshot`, with `laser-show.backend.output-errors/clear!` first. A live edit between ticks is two snapshots. If every step happens and the wire or the status shows the break, it's a bug: report it with the trace and the replay, and plan its fix on its own (the owner's, AGENTS.md § Safety Stage). If a step can't happen in the code, the model is wrong: fix the action from the code, say what was wrong, and rerun. The first replay found one such error: the model had `report-skips!` count a disabled unknown effect, but `laser-show.animation.chains/flatten-chain` drops disabled items, so disabling it clears the error. Never weaken an invariant to make a run pass.

## When to change this model

When the runner lists a covered change that alters a step, its order, a branch, a failure path, a reported key or a promise, change the action from the code, update its row here, rerun, and show the changed check can still fail: break the code the way the invariant guards against, uncommitted, change the model to match, see TLC go red, then `git restore` both. These breaks were each made in the model and caught: calibration after the zone (P1), `normalize` reading a zone with an unknown key (P1, P2a), an unknown effect skipped instead of dark (P2b on a show), `fill` after `apply-safety` (P3), no report of `[:safety id]` in `guard-safety`'s catch (P4a), no `sanitize-frame` (P1, P3), and the zone read from a second `laser-show.animation.show-time/latest` (P1, in 6 steps: an edit and a tick between the two reads). Update each Recorded cell the change moves, with the runner's trace id, in the same commit, and say why. Then move the `Sync:` commit, in a commit of its own. For drift over several commits, use the `maintain-formal-verification-skill` skill.
