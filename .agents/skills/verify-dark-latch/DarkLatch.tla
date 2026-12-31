---- MODULE DarkLatch ----
EXTENDS Naturals, Sequences

CONSTANTS MaxPresses, MaxSleeps, MaxExternal

VARIABLES gen, engaged,
          app, queue, hand, turn,
          jobs, engine,
          clock, latest, waiting, slept, external,
          shown, hold,
          frame,
          owed, crossed, direct, current,
          presses, sleeps, externals

latchV == <<gen, engaged>>
eventV == <<app, queue, hand, turn>>
outputV == <<jobs, engine>>
clockV == <<clock, latest, waiting, slept, external>>
buttonV == <<shown, hold>>
ghostV == <<owed, crossed, direct, current>>
budgetV == <<presses, sleeps, externals>>
vars == <<latchV, eventV, outputV, clockV, buttonV, frame, ghostV, budgetV>>

Threads == {"fx", "input"}
Ev(t, g) == [t |-> t, g |-> g]
None == Ev("none", 0)
IdleClock == [at |-> "idle", lit |-> FALSE, release |-> 0, start |-> 0, stale |-> FALSE]
NoOwed == [estop |-> 0, blackout |-> 0, stop |-> FALSE]
NoFrame == [at |-> "idle", lit |-> FALSE, owed |-> {}, asked |-> NoOwed]

LitBy(a) == a.show \/ (a.pattern /\ ~a.estop)
Queued(t) == \E i \in 1..Len(queue) : queue[i].t = t
InHand(t) == \E d \in Threads : hand[d].t = t
EstopOn == app.estop \/ InHand("estop") \/ Queued("estop") \/ clock.at = "wake" \/ Queued("wake")
BlackoutPending == InHand("blackout") \/ Queued("blackout") \/ turn.t = "blackout"
OvertakesFrom(who, g) ==
    \/ \E d \in Threads \ {who} : hand[d] # None /\ hand[d].g <= g
    \/ who # "clock" /\ clock.at = "wake" /\ clock.release <= g

Promised == (IF owed.estop = 0 THEN {} ELSE IF EstopOn THEN {"estop"} ELSE {"cleared"})
            \cup (IF owed.blackout = 0 THEN {} ELSE {"blackout"})
            \cup (IF owed.stop THEN {"stop"} ELSE {})

Init ==
    /\ gen = 1
    /\ engaged = FALSE
    /\ app \in [estop : {FALSE}, held : {FALSE}, show : BOOLEAN, pattern : BOOLEAN, run : BOOLEAN, latchGen : {0}]
    /\ queue = <<>>
    /\ hand = [d \in Threads |-> None]
    /\ turn = None
    /\ jobs = <<>>
    /\ engine = app.run
    /\ clock = IdleClock
    /\ latest = [lit |-> LitBy(app), fresh |-> TRUE]
    /\ waiting = FALSE
    /\ slept = FALSE
    /\ external = 0
    /\ shown = app.run
    /\ hold = 0
    /\ frame = NoFrame
    /\ owed = NoOwed
    /\ crossed = FALSE
    /\ direct = FALSE
    /\ current = TRUE
    /\ presses = 0
    /\ sleeps = 0
    /\ externals = 0

Take(d, t, g) ==
    /\ hand[d] = None
    /\ presses < MaxPresses
    /\ hand' = [hand EXCEPT ![d] = Ev(t, g)]
    /\ presses' = presses + 1
    /\ UNCHANGED <<app, queue, turn, outputV, clockV, shown, crossed, direct, current, sleeps, externals>>

Engage ==
    /\ gen' = gen + 1
    /\ engaged' = TRUE

PressEstop ==
    /\ Engage
    /\ Take("fx", "estop", gen + 1)
    /\ hold' = 0
    /\ owed' = [owed EXCEPT !.estop = gen + 1]
    /\ UNCHANGED frame

PressBlackout ==
    /\ Engage
    /\ \E d \in Threads : Take(d, "blackout", gen + 1)
    /\ owed' = [owed EXCEPT !.blackout = gen + 1]
    /\ UNCHANGED <<hold, frame>>

PressStop ==
    /\ shown
    /\ Engage
    /\ Take("fx", "stop", gen + 1)
    /\ owed' = [owed EXCEPT !.stop = TRUE]
    /\ UNCHANGED <<hold, frame>>

ReleaseHeldEstop ==
    /\ owed.estop # 0
    /\ hold = 2 \/ ~latest.fresh
    /\ Take("fx", "clear", gen)
    /\ UNCHANGED <<latchV, hold, frame, owed>>

PressStream ==
    /\ ~shown
    /\ Take("fx", "stream", gen)
    /\ owed' = [owed EXCEPT !.stop = FALSE]
    /\ frame' = [frame EXCEPT !.owed = @ \ {"stop"}]
    /\ UNCHANGED <<latchV, hold>>

QueuePress ==
    \E d \in Threads :
        /\ hand[d] # None
        /\ queue' = Append(queue, hand[d])
        /\ hand' = [hand EXCEPT ![d] = None]
        /\ crossed' = (crossed \/ OvertakesFrom(d, hand[d].g))
        /\ UNCHANGED <<latchV, app, turn, outputV, clockV, buttonV, frame, owed, direct, current, budgetV>>

PressStart ==
    /\ \E d \in Threads : hand[d] = None
    /\ presses < MaxPresses
    /\ queue' = Append(queue, Ev("start", gen))
    /\ presses' = presses + 1
    /\ UNCHANGED <<latchV, app, hand, turn, outputV, clockV, buttonV, frame, ghostV, sleeps, externals>>

ExternalStart ==
    /\ external = 0
    /\ externals < MaxExternal
    /\ external' = gen
    /\ externals' = externals + 1
    /\ UNCHANGED <<latchV, eventV, outputV, clock, latest, waiting, slept, buttonV, frame, ghostV, presses, sleeps>>

Render ==
    /\ shown # app.run
    /\ shown' = app.run
    /\ UNCHANGED <<latchV, eventV, outputV, clockV, hold, frame, ghostV, budgetV>>

Handle(t) ==
    /\ turn = None
    /\ queue # <<>>
    /\ Head(queue).t = t
    /\ queue' = Tail(queue)
    /\ UNCHANGED <<hand, latchV, engine, clockV, buttonV, crossed, budgetV>>

FollowUp(t) ==
    /\ turn.t = t
    /\ turn' = None
    /\ UNCHANGED <<queue, hand, outputV, clockV, buttonV, frame, owed, crossed, budgetV>>

Write(a) ==
    /\ app' = a
    /\ current' = (current /\ a = app)

Lifted(o, g) ==
    (IF ~EstopOn /\ g >= o.estop THEN {"estop"} ELSE {})
    \cup (IF ~app.estop /\ g >= o.estop THEN {"cleared"} ELSE {})
    \cup (IF ~app.estop /\ g >= o.blackout THEN {"blackout"} ELSE {})

HandleStart ==
    LET g == Head(queue).g IN
    /\ Handle("start")
    /\ Write(IF app.estop THEN app ELSE [app EXCEPT !.show = TRUE])
    /\ owed' = [owed EXCEPT !.estop = IF "estop" \in Lifted(owed, g) THEN 0 ELSE @,
                            !.blackout = IF "blackout" \in Lifted(owed, g) THEN 0 ELSE @]
    /\ frame' = [frame EXCEPT !.owed = @ \ Lifted(frame.asked, g)]
    /\ UNCHANGED <<turn, jobs, direct>>

Newest(a, b) == IF a >= b THEN a ELSE b

HandleBlackout ==
    /\ Handle("blackout")
    /\ IF app.estop
       THEN Write([app EXCEPT !.latchGen = Newest(@, Head(queue).g)]) /\ turn' = None
       ELSE Write([app EXCEPT !.show = FALSE]) /\ turn' = Head(queue)
    /\ UNCHANGED <<jobs, frame, owed, direct>>

BlackoutFollowUp ==
    /\ FollowUp("blackout")
    /\ Write([app EXCEPT !.pattern = FALSE, !.latchGen = Newest(@, turn.g)])
    /\ UNCHANGED <<latchV, direct>>

HandleEstop ==
    /\ Handle("estop")
    /\ IF app.estop
       THEN Write([app EXCEPT !.held = TRUE]) /\ turn' = None
       ELSE Write([app EXCEPT !.estop = TRUE, !.held = FALSE, !.show = FALSE]) /\ turn' = Ev("estop", 0)
    /\ UNCHANGED <<jobs, frame, owed, direct>>

HandleWake ==
    /\ Handle("wake")
    /\ IF app.estop
       THEN Write(app) /\ turn' = None
       ELSE Write([app EXCEPT !.estop = TRUE, !.held = FALSE, !.show = FALSE]) /\ turn' = Ev("estop", 0)
    /\ UNCHANGED <<jobs, frame, owed, direct>>

EstopFollowUp ==
    /\ FollowUp("estop")
    /\ Write([app EXCEPT !.pattern = FALSE])
    /\ UNCHANGED <<latchV, direct>>

HandleClear ==
    /\ Handle("clear")
    /\ IF app.estop /\ app.held
       THEN Write([app EXCEPT !.estop = FALSE, !.held = FALSE, !.show = FALSE]) /\ turn' = Ev("release", Head(queue).g)
       ELSE Write(app) /\ turn' = None
    /\ UNCHANGED <<jobs, frame, owed, direct>>

HandleStop ==
    /\ Handle("stop")
    /\ Write([app EXCEPT !.run = FALSE])
    /\ jobs' = <<"stop">>
    /\ UNCHANGED <<turn, frame, owed, direct>>

HandleStream ==
    /\ Handle("stream")
    /\ Write([app EXCEPT !.run = TRUE])
    /\ jobs' = IF jobs # <<>> /\ jobs[Len(jobs)] = "sync" THEN jobs ELSE Append(jobs, "sync")
    /\ turn' = IF app.estop THEN None ELSE Ev("release", Head(queue).g)
    /\ UNCHANGED <<frame, owed, direct>>

EventReleases ==
    /\ FollowUp("release")
    /\ engaged' = (engaged /\ turn.g # gen)
    /\ direct' = (direct \/ (engaged /\ turn.g = gen))
    /\ UNCHANGED <<gen, app, current>>

LifecycleRuns ==
    /\ jobs # <<>>
    /\ engine' = (Head(jobs) = "sync")
    /\ jobs' = Tail(jobs)
    /\ UNCHANGED <<latchV, eventV, clockV, buttonV, frame, ghostV, budgetV>>

ComputerSleeps ==
    /\ sleeps < MaxSleeps
    /\ sleeps' = sleeps + 1
    /\ slept' = TRUE
    /\ latest' = [latest EXCEPT !.fresh = FALSE]
    /\ clock' = [clock EXCEPT !.stale = (clock.at = "read")]
    /\ UNCHANGED <<latchV, eventV, outputV, waiting, external, buttonV, frame, ghostV, presses, externals>>

Guarded == app.run /\ ~app.estop

ClockWakes ==
    /\ clock.at = "idle"
    /\ slept /\ ~waiting /\ Guarded
    /\ Engage
    /\ slept' = FALSE
    /\ waiting' = TRUE
    /\ clock' = [IdleClock EXCEPT !.at = "wake", !.release = gen + 1]
    /\ owed' = [owed EXCEPT !.estop = gen + 1]
    /\ UNCHANGED <<eventV, outputV, latest, external, buttonV, frame, crossed, direct, current, budgetV>>

QueueWake ==
    /\ clock.at = "wake"
    /\ queue' = Append(queue, Ev("wake", clock.release))
    /\ clock' = IdleClock
    /\ crossed' = (crossed \/ OvertakesFrom("clock", clock.release))
    /\ UNCHANGED <<latchV, app, hand, turn, outputV, latest, waiting, slept, external, buttonV, frame, owed, direct,
                   current, budgetV>>

TickReads ==
    /\ clock.at = "idle"
    /\ ~Guarded \/ (~waiting /\ ~slept)
    /\ clock' = [at |-> "read", lit |-> LitBy(app), release |-> IF app.estop THEN 0 ELSE app.latchGen,
                 start |-> external, stale |-> FALSE]
    /\ waiting' = FALSE
    /\ slept' = FALSE
    /\ external' = 0
    /\ hold' = IF hold = 0 THEN 1 ELSE hold
    /\ current' = TRUE
    /\ UNCHANGED <<latchV, eventV, outputV, latest, shown, frame, owed, crossed, direct, budgetV>>

TickPublishes ==
    /\ clock.at = "read"
    /\ latest' = [lit |-> clock.lit, fresh |-> ~clock.stale]
    /\ clock' = [clock EXCEPT !.at = "published"]
    /\ UNCHANGED <<latchV, eventV, outputV, waiting, slept, external, buttonV, frame, ghostV, budgetV>>

TickReleases ==
    /\ clock.at = "published"
    /\ engaged' = (engaged /\ clock.release # gen)
    /\ clock' = [clock EXCEPT !.at = "released"]
    /\ UNCHANGED <<gen, eventV, outputV, latest, waiting, slept, external, buttonV, frame, ghostV, budgetV>>

TickReports ==
    /\ clock.at = "released"
    /\ queue' = IF clock.start = 0 THEN queue ELSE Append(queue, Ev("start", clock.start))
    /\ clock' = IdleClock
    /\ hold' = IF hold = 1 THEN 2 ELSE hold
    /\ UNCHANGED <<latchV, app, hand, turn, outputV, latest, waiting, slept, external, shown, frame, ghostV, budgetV>>

AskLatch ==
    /\ frame.at = "idle"
    /\ engine
    /\ ~engaged
    /\ Promised # {}
    /\ frame' = [at |-> "asked", lit |-> FALSE, owed |-> Promised, asked |-> owed]
    /\ UNCHANGED <<latchV, eventV, outputV, clockV, buttonV, ghostV, budgetV>>

ReadLatest ==
    /\ frame.at = "asked"
    /\ frame' = [frame EXCEPT !.at = "send", !.lit = latest.lit /\ latest.fresh]
    /\ UNCHANGED <<latchV, eventV, outputV, clockV, buttonV, ghostV, budgetV>>

SendFrame ==
    /\ frame.at = "send"
    /\ frame' = NoFrame
    /\ UNCHANGED <<latchV, eventV, outputV, clockV, buttonV, ghostV, budgetV>>

Next ==
    \/ PressEstop \/ PressBlackout \/ PressStop \/ ReleaseHeldEstop \/ PressStream \/ QueuePress \/ PressStart
    \/ ExternalStart \/ Render
    \/ HandleStart \/ HandleBlackout \/ BlackoutFollowUp \/ HandleEstop \/ HandleWake \/ EstopFollowUp
    \/ HandleClear \/ HandleStop \/ HandleStream \/ EventReleases
    \/ LifecycleRuns
    \/ ComputerSleeps \/ ClockWakes \/ QueueWake \/ TickReads \/ TickPublishes \/ TickReleases \/ TickReports
    \/ AskLatch \/ ReadLatest \/ SendFrame

Spec == Init /\ [][Next]_vars

LitWhile(p) == frame.at = "send" /\ frame.lit /\ p \in frame.owed

DarkFromEstop == ~LitWhile("estop")
DarkFromEstopInOrder == ~crossed => ~LitWhile("estop")

DarkAfterClear == ~LitWhile("cleared")

DarkFromBlackout == ~LitWhile("blackout")
DarkFromBlackoutInOrder == ~crossed => ~LitWhile("blackout")
DarkFromBlackoutByTicks == ~crossed /\ ~direct => ~LitWhile("blackout")

DarkFromStop == ~LitWhile("stop")

EstopHoldsShow == owed.estop # 0 /\ ~EstopOn /\ turn.t # "estop" => ~app.show
BlackoutHoldsShow == owed.blackout # 0 /\ ~BlackoutPending => ~app.show

Settled ==
    /\ queue = <<>> /\ turn = None /\ jobs = <<>>
    /\ \A d \in Threads : hand[d] = None
    /\ clock.at = "idle" /\ current /\ ~slept /\ ~waiting

LightComesBack == Settled /\ app.run /\ app.show => ~engaged
====
