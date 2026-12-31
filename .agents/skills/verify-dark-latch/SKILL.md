---
name: verify-dark-latch
description: TLC model of E-STOP, BLACKOUT and Stop streaming - the dark latch, the presses that engage it, the event queue, and the show clock's release. Use before changing or reviewing dark_latch.clj, latching.clj, engine.clj's E-STOP and BLACKOUT, wrap-dark, tick!'s release or the frame provider's latch check; when a dark-contract, latching or dark-controls test fails; or when asked whether light can come back after a press, or stay off.
---

# Verify the dark latch

`DarkLatch.tla` is how a press goes dark and how light comes back, across the threads that share it: the JavaFX thread and an input thread (MIDI, OSC, a gamepad), which engage `laser-show.backend.dark-latch` and then queue the event; the one event thread, which handles it; the show clock, which publishes ticks and releases BLACKOUT's latch; the output runtime's lifecycle thread; and a projector's streaming thread, whose frame provider asks the latch, then reads the newest tick. TLC tries every order of those steps. Read `docs/FORMAL_VERIFICATION.md` first if you have never used a model here.

`DarkLatchStart.tla` and `DarkLatchWake.tla` are the same model with other bounds: a start from outside (MIDI Clock's Start, MMC Play), and a computer that sleeps.

The latch is one number, a generation with an engaged bit: a press takes the next generation, and a release works only while its generation is still the newest. That is what the findings turn on: whoever pressed last owns the latch for everyone.

## Run it

```sh
clj -M:tlc .agents/skills/verify-dark-latch
```

Run it from the repo root. The runner compares each invariant's result with its Recorded cell below and exits:

- **0**: every invariant holds, as recorded.
- **1**: at least one breaks, and every result is as recorded: only the known findings. Today it is 1: FL1 to FL6.
- **3**: a result differs from its Recorded cell, or an invariant has no row. This is the one to read.
- **2**: a tool error.

## Does my change touch the model?

The model never reads `src/`. The runner's last line lists every covered file changed since the sync commit. A change touches the model when it:

- moves the engage out of `laser-show.events.latching/latching`, or puts anything between it and the queue;
- changes who engages or stamps (`laser-show.events.latching/engages`, `laser-show.events.latching/stamps?`), or adds a release of the latch;
- moves `laser-show.services.show-clock/tick!`'s release before its `laser-show.animation.show-time/publish!`, drops its E-STOP check, or reads app state twice in a tick;
- moves where `laser-show.events.latching/wrap-latch-gen` writes `[:vibe-runtime :latch-gen]`, which today is the last state of the press's chain;
- changes what E-STOP, its clear or BLACKOUT do to the transport and the test pattern, or lets something play while E-STOP is on (`laser-show.events.handlers.timing/wrap-dark`);
- moves the provider's latch check after its read of the tick;
- adds a way to start light that isn't handled in the order it was asked for: a report from the clock, a file read on a pool.

It doesn't when it changes what a cue draws, words, notices, which cues BLACKOUT holds, or the vibes' other roles. Then move the sync commit and nothing else. The events files change often: read the diff for the words above.

## The step table

| Action | Step in the code | Covers |
|---|---|---|
| `PressEstop` | E-STOP's button or menu item: `laser-show.events.latching/latching` calls `laser-show.backend.dark-latch/engage!` on the JavaFX thread; the event isn't queued yet | P1, P2 |
| `PressBlackout` | a BLACKOUT press (Esc, a button, a pad, a bound key) engages the latch on its own thread, the JavaFX one or an input's, and takes the generation as `:dark-latch/blackout`; not queued yet | P3, P5 |
| `PressStop` | Stop streaming, offered while the toolbar shows streaming on, engages the latch on the JavaFX thread; not queued yet | P4 |
| `ReleaseHeldEstop` | E-STOP's button let go after its hold (`laser-show.vibes.engine/clear-hold-ms`, 1 s, in which the clock ran a whole tick), stamped with `laser-show.backend.dark-latch/generation`; not queued yet | P2 |
| `PressStream` | Stream, offered while the toolbar shows streaming off, stamped the same way; not queued yet | P3, P4 |
| `QueuePress` | the app's dispatch queues that thread's event on the app's agent | P1, P5 |
| `PressStart` | Play, a cue, a pad or a show pressed on either thread, and queued: it touches no latch | P1 to P5 |
| `ExternalStart` | the MIDI thread takes a MIDI Clock Start or an MMC Play (`laser-show.input.midi-clock/on-mmc!`); the next tick reads it | P3b |
| `Render` | the toolbar's Stream button is drawn from the app state now | P4 |
| `HandleStart` | the event thread handles a start: the transport plays, or with E-STOP on stays stopped (`laser-show.events.handlers.timing/wrap-dark`) | P1 to P5 |
| `HandleBlackout` | `laser-show.vibes.engine/press` of BLACKOUT writes a stopped transport; its `:transport/stop` follows in the same turn. With E-STOP on it writes only the generation | P3 |
| `BlackoutFollowUp` | that `:transport/stop` turns the test pattern off, and `laser-show.events.latching/wrap-latch-gen` writes the generation to `[:vibe-runtime :latch-gen]` | P3, P5 |
| `HandleEstop` | `laser-show.vibes.engine/press` of E-STOP: on, every cue let go, the transport stopped; or, when it is on already, its hold begins | P1, P2 |
| `HandleWake` | `laser-show.vibes.engine/estop-on`, for the clock's wake: on, or nothing when it is on already | P1 |
| `EstopFollowUp` | E-STOP's `:transport/stop` turns the test pattern off | P1 |
| `HandleClear` | `laser-show.vibes.engine/release` of a held E-STOP: off, nothing playing; its release of the latch is the next step | P2 |
| `HandleStop` | `:idn/stop-multi-streaming`: streaming is off in app state, and `laser-show.backend.output-runtime/submit-stop!` queues the engines' stop | P4 |
| `HandleStream` | `:idn/start-multi-streaming`: streaming is on, `laser-show.backend.output-runtime/submit-sync!` queues a sync, and with E-STOP off the latch's release is the next step | P3, P4 |
| `EventReleases` | the `:output/release-dark-latch` effect: `laser-show.backend.dark-latch/release!` of the stamp, on the event thread, without waiting for a tick | P2, P3 |
| `LifecycleRuns` | the output runtime's lifecycle thread runs its next command: the engines stop, or start | P4 |
| `ComputerSleeps` | the computer sleeps 5 s or more: every tick published or under way before it is stale (`laser-show.animation.show-time/stale?`) | P1 |
| `ClockWakes` | `laser-show.services.show-clock/plan-iteration` sees the gap while streaming with E-STOP off, and dispatches E-STOP: the latch engages on the clock's thread; no tick until E-STOP is on or streaming off | P1 |
| `QueueWake` | that dispatch queues its event | P1 |
| `TickReads` | `laser-show.services.show-clock/tick!` reads app state once: what the tick draws, and which generation it may release (none with E-STOP on); it takes a start from outside too | P1 to P5 |
| `TickPublishes` | the tick's `laser-show.animation.show-time/publish!` | P2, P3 |
| `TickReleases` | the tick's `laser-show.backend.dark-latch/release!` of `[:vibe-runtime :latch-gen]` | P1, P3, P5 |
| `TickReports` | the tick dispatches its reports, a start from outside among them (`:show-clock/status`) | P3b |
| `AskLatch` | the frame provider (`laser-show.backend.multi-engine/create-projector-frame-provider`) asks `laser-show.backend.dark-latch/engaged?` and is told no | P1 to P4 |
| `ReadLatest` | the provider reads the newest tick (`laser-show.animation.show-time/latest`) and makes its frame, dark when it is stale | P1 to P4 |
| `SendFrame` | that frame goes out | P1 to P4 |

## The invariants

A frame is judged by the presses made before it asked the latch: one already under way when the press came may still go out. "A start" is one asked for after the press.

| Invariant | Property | Recorded | Says | Finding, and the harm |
|---|---|---|---|---|
| `DarkFromEstop` | P1 | BREAKS in 12 steps, trace 4fd1ed19 | From an E-STOP press until its hold clears it, no frame is lit | FL1: on two threads, E-STOP engages, and before its event is queued a BLACKOUT engages a later generation, is queued and handled; the next tick releases that generation, which was holding E-STOP too. A start then lights, until E-STOP's event is handled. Needs the JavaFX thread held up for a tick between two instructions, and a BLACKOUT and a start on another control in that time |
| `DarkLatch.DarkFromEstopInOrder` | P1a | holds | The same, when presses are queued in the order they engaged | what a lock around the engage and the queue would give |
| `DarkLatchStart.DarkFromEstopInOrder` | P1a | holds | The same, with a start from outside | |
| `DarkLatchWake.DarkFromEstopInOrder` | P1a | holds | The same, with a computer that sleeps: dark from its wake | |
| `DarkLatch.DarkAfterClear` | P2 | BREAKS in 17 steps, trace 570f2cb6 | After E-STOP is cleared, no frame is lit until something is started | FL2: the clear releases the latch at once, not after a tick, so a frame can still draw the last tick from before E-STOP. Needs the event thread held up from the press to the end of the 1 s hold; lit for one tick at most |
| `DarkLatchWake.DarkAfterClear` | P2 | holds | The same, after a wake | |
| `DarkFromBlackout` | P3 | BREAKS in 8 steps, trace efe945d0 | From a BLACKOUT press until something is started, no frame is lit | FL3, here with the two presses crossing |
| `DarkFromBlackoutInOrder` | P3 | BREAKS in 11 steps, trace d7f58320 | The same, when presses are queued in the order they engaged | FL3: Stream, pressed within a tick of BLACKOUT, releases the latch at once, as FL2's clear does; one tick at most |
| `DarkFromBlackoutByTicks` | P3a | holds | The same, when no event has released the latch, only ticks | the tick's way is right: it publishes the dark tick, then releases |
| `DarkFromStop` | P4 | BREAKS in 12 steps, trace 05e6e603 | From Stop streaming until Stream, no frame is lit | FL4: a BLACKOUT after it takes the latch over, a tick releases it, and a start lights every projector the output runtime hasn't stopped yet. That is at once, unless it is still waiting for another stop (up to about 1.5 s) |
| `DarkLatch.EstopHoldsShow` | P2b | holds | Once E-STOP is handled, nothing plays until something is started | |
| `DarkLatchWake.EstopHoldsShow` | P2b | holds | The same, after a wake | |
| `DarkLatch.BlackoutHoldsShow` | P3b | holds | Once BLACKOUT is handled, nothing plays until something is started | |
| `DarkLatchStart.BlackoutHoldsShow` | P3b | BREAKS in 10 steps, trace 4393fa7b | The same, with a start from outside | FL6: a MIDI Clock Start or MMC Play waits for the next tick, which reports it behind a BLACKOUT pressed after it. The transport then plays, and light stays on until the next press. Needs the two within a tick (17 ms), and MIDI transport on (off by default) |
| `LightComesBack` | P5 | BREAKS in 14 steps, trace e4e92ecc | With everything handled, streaming on, E-STOP off and the show playing, the latch is off | FL5: two BLACKOUTs at once on two threads, queued the other way round, leave the older generation in app state; no tick can release the newer one, and the lasers stay dark under a playing show until another BLACKOUT, or E-STOP |
| `DarkLatch.LightComesBackInOrder` | P5 | holds | The same, when presses are queued in the order they engaged | |
| `DarkLatchStart.LightComesBackInOrder` | P5 | holds | The same, with a start from outside | |
| `DarkLatchWake.LightComesBackInOrder` | P5 | holds | The same, after a wake | |

`latch_replay.clj` replays each finding on the real code: presses through `latching`, handled by the real event pipeline in the trace's order, ticks by `tick!`, frames by the projector's own provider. No engine, socket or device (use your platform's alias; about 15 s):

```sh
clj -M:mac-arm -i .agents/skills/verify-dark-latch/latch_replay.clj -m latch-replay
```

| Finding | It prints today | Once fixed |
|---|---|---|
| FL1 | 256 lit points after the ticks, with E-STOP pressed | 0 from the press on |
| FL2 | 256 lit points after the clear, 0 at the next tick | 0 |
| FL3 | 256 lit points after Stream, 0 at the next tick | 0 |
| FL4 | 256 lit points with the engines' stop not run yet | 0 |
| FL5 | 0 lit points 100 ticks after Play, the latch on | 256 |
| FL6 | 256 lit points after BLACKOUT, playing | 0 |

**Fixes checked in the model, not made.** With all three, every invariant of `DarkLatch.tla` holds at four presses: (1) the clear and Stream write their stamp to `[:vibe-runtime :latch-gen]`, and only a tick releases (FL2, FL3); (2) one lock around the engage or stamp and the queue (FL1, FL5); (3) a tick releases nothing while streaming is off (FL4). FL6 needs its own: a start from outside that came before a BLACKOUT is dropped.

Sync: `c2fa05547` (move it only after confirming the model describes the code at the new commit, in a commit of its own)

Covers: `src/laser_show/backend/dark_latch.clj`, `src/laser_show/events/latching.clj`,
  `src/laser_show/vibes/engine.clj` (press and release of E-STOP and BLACKOUT, estop-on), `src/laser_show/events/handlers/vibes.clj` (release), `src/laser_show/events/handlers/connection.clj`,
  `src/laser_show/events/handlers/timing.clj` (wrap-dark, the transport, MIDI's commands), `src/laser_show/events/core.clj` (the effects' order, the release effect),
  `src/laser_show/services/show_clock.clj` (tick! and plan-iteration), `src/laser_show/backend/multi_engine.clj` (create-projector-frame-provider), `src/laser_show/backend/output_runtime.clj` (its queue)

Bounds: one projector; two threads that press, one press each at a time; E-STOP, its clear, Stream and Stop streaming only on the JavaFX thread, BLACKOUT and starts on either. `DarkLatch`: three presses, over every start of playing or not, test pattern or not, streaming or not. `DarkLatchStart`: two presses and one start from outside. `DarkLatchWake`: two presses and one sleep. The rows that hold in `DarkLatch` hold at four presses too (3,466,072 distinct states), and at three with a sleep; run those by hand before a change to the latch itself.

Left out, and what would need each:
- What a frame holds: the safety zone, the calibration and the sanitizer are `verify-safety-stage`'s. A frame here is lit or not.
- The frame under way when a press comes, and what a buffered DAC has queued: light for up to a frame, or the driver's lead, after the press.
- Whether an engine is sending: its start, stop and close are `verify-output-lifecycle`'s. Here the lifecycle thread's command is one step.
- A handler that throws: the press's generation is never written, so the latch stays engaged (dark) until another press.
- A key bound to BLACKOUT while its press is on its way: `engages` reads the bindings at the press, the handler when it runs. A press that only the handler takes for BLACKOUT goes dark a tick later, with no latch.
- Timecode or a CDJ starting a show after BLACKOUT, which README allows; `laser-show.events.handlers.timing/handle-show-clock-apply-chase` refuses one reported before the press, by its `:restart` id. Auto-advance and a file read for the browser ask again before they start (`laser-show.vibes.rotation/due`, `:browser/item-read`).
- A computer that sleeps while E-STOP is being held, with a MIDI Start on its way: the show plays after the clear (FL6's cause; `EstopHoldsShow` breaks with a sleep and a start from outside together).
- E-STOP's hold dropped by a lost focus or the watchdog: it clears nothing.
- App start and `laser-show.app/stop!`, which releases the latch after the output runtime is drained.

## A red result: a bug, or the model?

A trace is a list of steps in the table's words. Replay it in `latch_replay.clj`'s way before you call it either: `press!` is a press that isn't queued, `queue!` queues it, `handle-all!` runs the event thread, `tick!` a whole tick, and the provider is `AskLatch` and `ReadLatest`. If every step happens and the lit points show the break, it's a bug: report it with the trace. If a step can't happen in the code, the model is wrong: fix the action from the code, say what was wrong, and rerun. Two such errors were found making it: a frame judged by a press made after it asked the latch, and a hold let go before a tick could pass. Never weaken an invariant to make a run pass.

## When to change this model

When a covered change alters a step, its order, a guard or a promise: change the action from the code, update its row, rerun, and show the changed check can still fail. These breaks were each made in the model and caught: the latch engaged by the handler, not the press (P1a, 3 steps); a release that ignores the generation (P1a, 12 steps); the clear stamped when it is handled (P1a, 18 steps); a clock that ticks on after a wake (P1a, 7 steps); a tick that releases before it publishes (P3a, 8 steps); BLACKOUT's generation written before its `:transport/stop` (P3a, 8 steps); a start that plays during E-STOP and a clear that keeps it (P2b, 16 steps); BLACKOUT that leaves the show playing (P3b, 4 steps); BLACKOUT that leaves no generation (P5, 10 steps). One was not: with no E-STOP check on the tick's release every row still holds, since nothing plays while E-STOP is on; that check is a second layer. Update each Recorded cell the change moves, with the runner's trace id, in the same commit, and say why. Then move the `Sync:` commit, in a commit of its own. For drift over several commits, use the `maintain-formal-verification-skill` skill.
