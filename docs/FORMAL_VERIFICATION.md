# Formal verification: the models, and when they change

Tests check the cases someone thought to write. Some promises in this app depend on the order in which several threads take their steps: a projector's streaming thread, Stop, the close, quitting. A test over real threads tries a few random orders per run; a race that shows up once in a hundred runs passes alone and stays unnamed. A **model checker** tries every order of a small description of those steps, and either prints the shortest order that breaks a promise or says no order does.

This page is for someone who has never seen TLA+. It says what a model is here, why it goes out of date, exactly which code changes mean it has to change, and how you find out.

## What a model is here

A model is a hand-written description, in TLA+, of the steps where threads meet: which shared value each step reads or writes, and what has to be true before it can run. TLC, TLA+'s model checker, starts from the first state and takes every enabled step in every order, checking each **invariant** (a promise that must hold in every state) as it goes. When one breaks, it prints the path that got there: a **counterexample**, also called a trace.

Each model lives in a verify skill, `.agents/skills/verify-<area>/`: the `.tla` spec, its `.cfg` (which invariants to check, and the bounds), and a SKILL.md with four records:

- the **step table**: one row per TLA+ action, saying which step in the code it stands for;
- the **invariant table**: one row per invariant, with its **Recorded** result at the sync commit: `holds`, or `BREAKS in N steps, trace XXXXXXXX` (the trace id is a short hash of the steps' action names, so a different path of the same length reads differently);
- the **coverage list**: the files the model describes;
- the **sync commit**: the commit at which someone last confirmed that the model describes that code.

One command runs every spec in a skill and tells each trace in the step table's words:

```sh
clj -M:tlc .agents/skills/verify-<area>
```

It compares each invariant's result with its Recorded cell and says `as recorded` or `CHANGED (recorded: …)` on each row. It exits:

- **0** when every invariant holds, as recorded;
- **1** when some break, and every result is as recorded: only the known findings;
- **3** when a result differs from its record (a break that holds, a hold that breaks, another step count or trace), or an invariant has no Recorded cell: read each `CHANGED` row;
- **2** on a tool error: TLC couldn't parse the spec, crashed or stopped short, git failed, or the jar is wrong. 2 wins over 3, and 3 over 1.

The first run downloads TLC (one pinned jar, checked by its sha256) into `~/.cache/laser-show/`.

### Why a model drifts

TLC never reads `src/`. It checks the description, not the code. When the code changes and the model doesn't, the check keeps passing while it describes code that no longer exists. That pass is the dangerous case, because it looks like a proof. So the model has to change with the code, by hand, whenever the change alters something the model describes.

### A small example

Two threads share a session. The streaming thread checks that it's still running, then sends. Stop clears `running`, and then a close closes the session. In TLA+, each step is an action; `pc` says where the streaming thread is, and `badSend` records a send to a closed session:

```text
---- MODULE StopRace ----
VARIABLES running, session, pc, badSend

Init == /\ running = TRUE
        /\ session = "open"
        /\ pc = "check"
        /\ badSend = FALSE

Check == /\ pc = "check"
         /\ running
         /\ pc' = "send"
         /\ UNCHANGED <<running, session, badSend>>

Send == /\ pc = "send"
        /\ badSend' = (badSend \/ session = "closed")
        /\ pc' = "check"
        /\ UNCHANGED <<running, session>>

Stop == /\ running
        /\ running' = FALSE
        /\ UNCHANGED <<session, pc, badSend>>

Close == /\ ~running
         /\ session = "open"
         /\ session' = "closed"
         /\ UNCHANGED <<running, pc, badSend>>

Next == Check \/ Send \/ Stop \/ Close

NoSendAfterClose == ~badSend
====
```

`/\` is "and", `\/` is "or", `~` is "not", and a primed name (`running'`) is that variable's value after the step. `Next` says a step is any one of the four actions; `NoSendAfterClose` is the invariant. The runner tells TLC's trace in the words of the step table:

```text
$ clj -M:tlc test-resources/tlc-fixture
TLC 2.19 (tla2tools 1.7.4, sha256 936a2620…), 1 worker
StopRace: 7 states to the last break, 0.7 s
  NoSendAfterClose (P1)  BREAKS in 4 steps, trace 04ef9d4b: as recorded
     start session = "open", badSend = FALSE, running = TRUE, pc = "check"
     1.  Check  the streaming loop sees :running? true
                pc = "send"
     2.  Stop   Stop clears :running?
                running = FALSE
     3.  Close  the session is closed
                session = "closed"
     4.  Send   the loop's :send-frame!
                badSend = TRUE, pc = "check"
StopRaceFixed: 5 states, 0.7 s
  NoSendAfterClose (P1)  holds: as recorded
Every result as recorded in the invariant table
Covered code changed since sync 8bc04d9c: none
```

Read it as a story: the loop saw it was running, Stop cleared the flag, the close closed the session, and the loop then sent on the closed session. The check passed between steps 1 and 4, but nothing checked again. `StopRaceFixed.tla` adds one guard to `Close` (`/\ pc = "check"`: close only when the loop isn't mid-send), and every order holds. Both specs, and the SKILL.md the runner reads, are in `test-resources/tlc-fixture/`.

## When the model has to change

Change the model in the same branch as a change to covered code that alters any of these:

1. **The order of two steps** in the step table. Swapping "clear the session" and "close it" is a different model.
2. **What one step does in one go.** A step split in two, two steps merged into one, or a lock added or removed. TLC treats each action as indivisible; if the code can be interrupted in the middle, the model must be too.
3. **Shared state another thread reads or writes:** a new atom or field, a new thread, or a new driver call.
4. **A guard:** a `closed?`, `running?` or session check added, removed or moved. In the example, the fix was one guard.
5. **A wait, timeout or deadline** added or removed, or a change to what happens when it runs out. Its value in milliseconds is not a trigger: the model treats time as "before" or "after", not as a number.
6. **The promise itself.** An invariant is the model's copy of a promise in a doc (for the output lifecycle, a C-n clause of `docs/OUTPUT_DRIVERS.md` §1.7). When the promise's wording changes, the invariant changes with it.
7. **A case the bounds can't reach.** A model checks a bounded world (one engine, one stop). A change that makes two engines share something, or lets a stop happen twice, needs the bounds widened.

## What doesn't need a model change

- Frame content, colour, and the safety stage's maths.
- A constant's value (a timeout's milliseconds, `DARK_FRAMES`' count when the model doesn't count it).
- Logging, status words and error messages.
- A rename: update the step table only. The docs test fails until you do, since every backticked namespaced name in a SKILL.md must resolve.
- A refactor that keeps every step and its order.

Each of these still moves the sync commit forward, once you've read the change and confirmed the model describes the code at the new commit.

## How you find out

- **The runner** prints, under the results, every covered file changed since the skill's sync commit, with the commits that changed them (an edit not yet committed, or a new file not yet added, too). A line other than `none` means someone has to read those changes against the step table. Exit 3 and a `CHANGED` row mean the model's answer moved: either the change you meant (a fix that makes a finding hold) or the thing to find out.
- **The integrator** runs the verify skill when a branch's diff touches a file in its coverage list or the skill's own specs. The `integrate` skill says which exit code lands, and what a branch that moves a Recorded cell or the sync commit owes.
- **The docs test** (`laser-show.docs-test`, in CI) fails when a function a step table names is renamed or moved.
- **The maintain skill** (`maintain-formal-verification-skill`) is the upkeep pass for drift that built up across commits that skipped the model.

CI doesn't run TLC: a model's result depends only on its spec, so rerunning it on every push proves nothing about the code.

## When TLC goes red

A broken invariant after a change means one of two things: the model is wrong (it lets a step happen that the code can't take), or the code is wrong. To tell which, replay the trace against the real code, one step per action, in the order TLC printed. For the output lifecycle that means the recording driver (`laser-show.output.recording-driver/recording-driver`), whose hooks hold a thread where the trace says.

- A step the code can't take: the model is wrong. Fix the model and say what was wrong.
- Every step happens: it's a bug in the code. Report it with the trace in the code's words, and plan the fix on its own (a safety-stage fix needs the owner, AGENTS.md § Safety Stage).

Never weaken an invariant, or remove a step, to make TLC pass. A model that has never been seen to fail proves nothing: after you change it, break the code the way the invariant guards against, change the model to match, and check that TLC goes red.

## Models in this repo

Each verify skill adds its own section here: what it models, its invariants in plain words, and a worked example of each trigger above from its own code.

### The output lifecycle (`verify-output-lifecycle`)

`.agents/skills/verify-output-lifecycle/` models how a projector's output starts, stops and closes, across the threads that share it: the projector's streaming thread (`output-streaming-<id>`), Stop on the lifecycle thread (`stop-all!`, then `close!`), the `output-close-<id>` thread that calls the driver's `:close!`, the `output-status` poll, and quitting (`drain!`). `OutputEngine.tla` is one engine, one Stop and a second after it; `OutputRuntime.tla` is the runtime starting that engine while `drain!` closes it. The code is `src/laser_show/backend/streaming_engine.clj` and `src/laser_show/backend/output_runtime.clj`; the promises are C-3, C-4, C-8, C-9 and C-13 of `docs/OUTPUT_DRIVERS.md` §1.7, for the push loop and the buffered drivers' pull loop (§1.6a). The skill's step table says which line each step is, its invariant table records what TLC finds today (each break with its trace id), and `replays/` there holds a replay of each finding against the real engine.

Its promises, in plain words:

- **P1, dark before close.** When Stop closes a projector after waiting for its streaming thread to end, the last frame the driver got was `[]`. C-13's own exemptions owe nothing: a stop that gave up waiting (its wait ran out or was interrupted), a `{:reopen? true}` error, a session that got no frame, and a tail send that throws. Over UDP a lost close otherwise leaves the DAC drawing its last, lit, picture after Stop. The skill checks P1 once whole and once on each of the four paths that break it today, so a fix to one shows as its own row.
- **P1b.** The same, with all of the last three frames `[]`: what the recording driver checks. It is reported, not promised.
- **P2, nothing after the close.** No `:send-frame!`, `:ready?`, `:on-error` or `:status` starts on a session after its `:close!` began, nothing but its `:close!` follows a `{:reopen? true}` throw, and `:close!` runs once. Otherwise a lit frame reaches a closed DAC, or an add-on uses a handle it has freed.
- **P3, nothing left after quitting.** From the moment `drain!` returns, no engine is running and no session is left open. Otherwise a projector streams after Quit, and nothing in the app can stop it.

Today P1, P1b, P2 and P3 each break on known paths. The skill's invariant table has each one with its finding, and what has been fixed; the owner accepted what is left on 2026-12-23 as too rare to be worth the code, so none is planned.

**Does my change touch it?** If your diff to `streaming_engine.clj` or `output_runtime.clj` changes any line a step-table row names, or adds a read or write of `:running?`, `:session`, `:stop-deadline`, `!registry`, `!runtime` or `!queue`, or a driver call, read the triggers below against it. Each example is a change made to this code (at a0d02b10, uncommitted, then restored), with the model change it forced and what TLC then said against today's model:

1. **Order.** `close!` clears `:session` with `reset-vals!` and only then starts the close. Swap them (call `close-session!` on `@(:session engine)`, then `reset!` it to nil) and the model's one step `CloseClearsSession` becomes two in the other order. TLC: `CloseAtMostOnce` (P2e), which held, breaks in 9 steps: between the two halves, `open-session!`'s own `compare-and-set!` of `:session` still finds the session and closes it a second time.
2. **One step in one go.** `poll-driver-status!` reads `:session`, then `@running?`, then calls `:status`: three steps, and a close can come between them (FV5). A fix that does all three under one lock `close!` also takes makes them one action, and `NoStatusAfterClose` should then hold. The other way round, splitting `stop-all!`'s deadline and CAS across a call that can block would let time pass between them, which the model now forbids.
3. **Shared state.** A new flag that `close!` sets and the loop reads before `:send-frame!` (one way FV3 could have been fixed) is a new variable, written by `CloseClearsSession`. Its read is an action of its own before `SendLit`, not part of it: the code reads the flag and then calls the driver, and a close can come between the two, so the model must let it. Only code that makes the read and the call's start one atomic step (it can't without a lock held across the call, which C-4 forbids) earns one action. A new driver call (a `:flush!` before `:close!`) is a new action, and P2 must say whether it may follow the close.
4. **A guard.** Dropping `@running?` from `poll-driver-status!` removes `StatusSeesRunning`'s guard: `NoStatusAfterClose` breaks in 9 steps on a new path (trace 2a1cc238, not 4ff474b8), a poll that starts after Stop cleared `:running?`.
5. **A wait.** `stop-all!` joins the streaming thread before it closes. Drop the join and the `Join*` actions go: an ordinary Stop then closes under a lit send, so `DarkBeforeClose` and `NoLoopCallAfterClose` break on a plain Stop. Changing `STOP_JOIN_MS` from 1000 to 2000 ms changes nothing in the model: time there is only "before the cutoff", "after it" and "after the deadline".
6. **The promise.** C-13 says a stop sends `[]` "up to 3 times"; the owner read that as "at least one `[]` last, whenever the app didn't give up waiting" (`DarkBeforeClose`), with "all 3" reported beside it (`DarkTailOfThree`). If C-13 comes to promise all three, P1b becomes the promise and the skill's tables change with it. Its exemptions are its own words: "after a tail send that throws" is a tail send, so a loop send that throws after Stop's CAS is no exemption (`DarkAfterSendThrew`, FV10).
7. **The bounds.** The model has one engine, one Stop and a second after its CAS (`drain!`'s after a user's). `stop-all!` stops several engines under one deadline and joins them in turn, so a later engine has less time for its tail. A change that depends on that, or on `open!` after `drain!` starting engines again, needs the model widened first.

A change that only touches frame content, the safety stage, stats, logging, status words, `output-errors` or the thumbnail's run tokens leaves the model alone: move the sync commit, in a commit of its own, once you've read it.

### The safety stage (`verify-safety-stage`)

`.agents/skills/verify-safety-stage/` models how one projector's frame is made and checked: an event handler editing the zone, the calibration chain or what the laser draws; the show clock's tick publishing a snapshot of that state; and the projector's streaming thread, whose frame provider reads the newest snapshot and takes the frame through its calibration, its safety zone (`guard-safety`, `normalize`, `apply-safety`) and the sanitizer (`sanitize-frame`) to the driver. The projector's status is the output-errors keys the stages write, as `projector-status` reads them, with what `status-errors` derives from the laser's settings at the poll. `SafetyStage.tla` models the wiring, not the geometry: a point is one of five positions, and `apply-safety` lights only the allowed ones, which its own tests check. The code is `src/laser_show/backend/multi_engine.clj`, `src/laser_show/animation/safety.clj`, `src/laser_show/idn/frame_rules.clj`, the calibration path of `src/laser_show/animation/effects.clj` and the test pattern; the promises are AGENTS.md's § Safety Stage invariants.

Its promises, in plain words:

- **P1, light only where the zone allows.** A point is lit on the wire only if the zone its frame was made with parsed, and the point is inside the limit and outside every blocked area. Otherwise light reaches an audience or a mirror the zone was drawn to keep it from.
- **P2, a failure goes dark.** A frame made with a zone that can't be read is dark, from the first frame (P2a); so is one made while the calibration names an effect this build doesn't have (P2b, and P2b on a show's frame alone), and one whose calibration fails (P2c): it throws as a whole, one of its effects that is on fails (P2d), or what is saved isn't a list of effects (P2e). An effect that is off is no failure. Otherwise a zone that fails open lights the whole range, or an uncalibrated frame lands where the calibration would have moved it.
- **P3, the zone is the last stage.** Every frame a driver gets went through the sanitizer last, and a lit one through the safety zone just before it. Otherwise a stage after the zone moves light out of it.
- **P4, the status tells the truth.** When the last frame was forced dark by one of P2's causes, the status is an error (P4a); it is OK only when the laser's settings have no such cause and the last frame wasn't forced dark (P4b), except a calibration that can be read and fails only when it's drawn, such as a Corner Pin whose corner is text: idle, that laser reads OK until something is drawn, while one whose saved calibration can't be read is an error from the start; and, reported but not promised, it is an error only when the settings or the last frame's snapshot have one (P4c). Otherwise a laser reads ready and shows nothing.
- **P5, the test pattern stays under its ceiling.** No point of the test pattern on the wire is above `max-brightness`, whatever the calibration does to it. Otherwise a colour curve makes the pattern someone stands beside brighter than half power.

Every promise holds today. The skill's invariant table has the nine findings fixed on the way (FS1 to FS9), and its `replay.clj` replays each against the real code.

**Does my change touch it?** If your diff changes a step the step table names, read the triggers below against it. Each example is a change made to this model at bd157143, with what TLC then said:

1. **Order.** `guard-safety` calibrates, fills, then applies the zone. Apply the zone before the calibration and `LitOnlyInsideZone` (P1) breaks in 4 steps: the `known` effect moves the centre out of a limit the zone already passed. Put `fill` after `apply-safety` and `SafetyLastThenSanitized` (P3) breaks in 4.
2. **One step in one go.** The provider reads `show-time/latest` once per frame, and every stage uses that one snapshot. Read it again for the zone (two `ReadLatest`s, one for the content and chain, one for the zone) and P1 breaks in 6 steps: a zone edit and a tick land between the two reads, and a frame made for the old zone is clipped to the new one.
3. **Shared state.** The output-errors map is what the stages share with the status poll. A new key the status reads as an error (as `[:provider id]` is today, left out) is a new error in `Status`, and P4c then has to say what causes it. A stage that reads app state directly, not the snapshot, is a new read of `zone`, `chain` or `draw` in its action, which a live edit can come between.
4. **A guard.** `normalize` throws on a key other than `:limit` and `:blocked`. Let it read such a zone as its limit and P1 and P2a both break in 4 steps. Skip an unknown effect instead of returning `[]` and P2b breaks on a show too; skip one that fails and P2d breaks. Drop `guard-safety`'s report of `[:safety id]` and `ErrorWhenForcedDark` (P4a) breaks in 4 steps.
5. **A wait.** The provider's `show-time/stale?` check turns a stale snapshot into a nil frame. The model leaves it out: it has no clock, and a stale snapshot is dark with no safety cause. Changing `STALE_MS` changes nothing; a change that sends the last frame again when the clock stalls, instead of nil, is a new frame source and needs a `Stalled` action and P1 checked against it.
6. **The promise.** P2b says a frame with an unknown effect is dark, the words of its error. If the owner decides the test pattern's outline may stay lit (it is inside the zone, and it helps calibrating), P2b becomes "the calibrated content is dark" and the error's words change with it; if not, `test-pattern-frame` goes dark with the content, and P2b holds (checked: 0 breaks of P2b with that change).
7. **The bounds.** One projector, two slots of calibration, one edit. `[:effect instance]` keys are shared by every chain that holds that instance; today no light and no status reads them. A change that decides from them whether a laser is dark needs a second projector. Groups of effects need a chain with a group.

A change that only touches the geometry inside `apply-safety` or `cut-frame`, a limit's value, log text, a status's words or stats leaves the model alone: move the sync commit, in a commit of its own, once you've read it.

### The dark latch (`verify-dark-latch`)

`.agents/skills/verify-dark-latch/` models how E-STOP, BLACKOUT and Stop streaming go dark, and how light comes back: a press engages the latch on its own thread and then queues its event; the event thread handles it; the show clock publishes a tick and then releases BLACKOUT's latch; and the projector's frame provider asks the latch before it reads the newest tick. `DarkLatch.tla` is the model; `DarkLatchStart.tla` adds a start from MIDI Clock or MMC, and `DarkLatchWake.tla` a computer that sleeps. The code is `src/laser_show/backend/dark_latch.clj`, `src/laser_show/events/latching.clj`, `tick!` in `src/laser_show/services/show_clock.clj`, and E-STOP and BLACKOUT in `src/laser_show/vibes/engine.clj`; the promises are README's.

Its promises, in plain words:

- **P1, E-STOP is dark from the press.** No frame that asks the latch after the press is lit until E-STOP's hold clears it. Otherwise the button someone hits because a person is in the beam doesn't stop it.
- **P2, clearing E-STOP lights nothing.** After the clear it stays dark until something is started. Otherwise light comes back on people who were told it was safe.
- **P3, BLACKOUT is dark until a start** asked for after it. Otherwise the show relights by itself.
- **P4, Stop streaming is dark until Stream.** Otherwise a projector lights after someone was told the lasers are off.
- **P5, the light does come back.** With everything handled and the show playing, the latch is off. Otherwise the lasers stay dark under a playing show, and nothing says why.

P5 holds, and P1 holds whenever presses are queued in the order they engaged the latch. P1 to P4 each break on a known path that needs two controls, or two presses, within about a tick, or a thread held up. The owner accepted those on 2026-12-30 as too small to fix; the skill's invariant table has each with its finding (FL1 to FL6, FL5 fixed), and its `latch_replay.clj` replays them on the real code.

**Does my change touch it?** Each example is a change to this code, with what TLC says of the model changed to match:

1. **Order.** `tick!` publishes, then releases. Release first and `DarkFromBlackoutByTicks` breaks in 8 steps: a frame gets in between, off the tick from before BLACKOUT.
2. **One step in one go.** A press is two steps, the engage and the queue, and another thread's press can come between them (FL1). One lock around both makes them one action, and `DarkFromEstop` then holds.
3. **Shared state.** The latch is one generation for three holders: E-STOP, BLACKOUT and Stop streaming. A bit for each is a new variable, and each release then clears its own.
4. **A guard.** A release compares its generation with the newest. Drop that and `DarkFromEstopInOrder` breaks in 12 steps: a BLACKOUT's release undoes the E-STOP after it.
5. **A wait.** After a wake the clock makes no tick until E-STOP is on. Drop that wait and the engage, and `DarkFromEstopInOrder` breaks in 7 steps in `DarkLatchWake`. Changing `WAKE_GAP_MS` or `STALE_MS` changes nothing: time here is only fresh or stale.
6. **The promise.** README lets timecode start a show after BLACKOUT. If MIDI's Start is to count as such a start too, FL6 isn't a break: a start from outside then ends P3's promise whenever it was sent.
7. **The bounds.** One press at a time on each of two threads. A change that lets one input press twice before its first is queued, or another thread press E-STOP, needs the model widened first.

A change to what a cue draws, to which cues BLACKOUT holds or to the other vibe roles leaves the model alone: move the sync commit, in a commit of its own, once you've read it.
