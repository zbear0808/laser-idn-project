# Formal verification: the models, and when they change

Tests check the cases someone thought to write. Some promises in this app depend on the order in which several threads take their steps: a projector's streaming thread, Stop, the close, quitting. A test over real threads tries a few random orders per run; a race that shows up once in a hundred runs passes alone and stays unnamed. A **model checker** tries every order of a small description of those steps, and either prints the shortest order that breaks a promise or says no order does.

This page is for someone who has never seen TLA+. It says what a model is here, why it goes out of date, exactly which code changes mean it has to change, and how you find out.

## What a model is here

A model is a hand-written description, in TLA+, of the steps where threads meet: which shared value each step reads or writes, and what has to be true before it can run. TLC, TLA+'s model checker, starts from the first state and takes every enabled step in every order, checking each **invariant** (a promise that must hold in every state) as it goes. When one breaks, it prints the path that got there: a **counterexample**, also called a trace.

Each model lives in a verify skill, `.agents/skills/verify-<area>/`: the `.tla` spec, its `.cfg` (which invariants to check, and the bounds), and a SKILL.md with three records:

- the **step table**: one row per TLA+ action, saying which step in the code it stands for;
- the **coverage list**: the files the model describes;
- the **sync commit**: the commit at which someone last confirmed that the model describes that code.

One command runs every spec in a skill and tells each trace in the step table's words:

```sh
clj -M:tlc .agents/skills/verify-<area>
```

It exits 0 when every invariant held, 1 when one breaks, and 2 on a tool error. The first run downloads TLC (one pinned jar, checked by its sha256) into `~/.cache/laser-show/`.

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
  NoSendAfterClose (P1)  BREAKS in 4 steps:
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
  NoSendAfterClose (P1)  holds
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

- **The runner** prints, under the results, every covered file changed since the skill's sync commit, with the commits that changed them (and an edit not yet committed). A line other than `none` means someone has to read those changes against the step table.
- **The integrator** runs the verify skill when a branch's diff touches a file in its coverage list, and checks that the branch moved the sync commit in a commit of its own (the `integrate` skill).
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
