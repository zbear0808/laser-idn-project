---- MODULE OutputRuntime ----

Stoppers == {"lifecycle", "drain"}

VARIABLES runtime, queuedStop, stopSubmitted, registry,
          running, thread, session,
          lc, dc, st, stopping,
          firstWaitEnds, interrupted

vars == <<runtime, queuedStop, stopSubmitted, registry, running, thread, session, lc, dc, st, stopping,
          firstWaitEnds, interrupted>>

drainer == <<firstWaitEnds, interrupted>>

Init ==
    /\ runtime = "open"
    /\ queuedStop = FALSE
    /\ stopSubmitted = FALSE
    /\ registry = FALSE
    /\ running = FALSE
    /\ thread = "none"
    /\ session = "none"
    /\ lc = "sync"
    /\ dc = "idle"
    /\ st = [t \in Stoppers |-> "idle"]
    /\ stopping = [t \in Stoppers |-> FALSE]
    /\ firstWaitEnds \in BOOLEAN
    /\ interrupted = FALSE

Return(t) ==
    IF t = "lifecycle"
    THEN /\ lc' = "next"
         /\ UNCHANGED dc
    ELSE /\ dc' = "returned"
         /\ UNCHANGED lc

SubmitStop ==
    /\ runtime = "open"
    /\ ~stopSubmitted
    /\ stopSubmitted' = TRUE
    /\ queuedStop' = TRUE
    /\ UNCHANGED <<runtime, registry, running, thread, session, lc, dc, st, stopping, drainer>>

SyncSeesOpen ==
    /\ lc = "sync"
    /\ runtime = "open"
    /\ lc' = "register"
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, thread, session, dc, st, stopping, drainer>>

SyncSeesClosed ==
    /\ lc = "sync"
    /\ runtime = "closed"
    /\ lc' = "next"
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, thread, session, dc, st, stopping, drainer>>

RegisterEngine ==
    /\ lc = "register"
    /\ IF runtime = "open"
       THEN /\ registry' = TRUE
            /\ lc' = "start"
       ELSE /\ lc' = "next"
            /\ UNCHANGED registry
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, running, thread, session, dc, st, stopping, drainer>>

StartEngine ==
    /\ lc = "start"
    /\ running' = TRUE
    /\ thread' = "alive"
    /\ lc' = "recheck"
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, session, dc, st, stopping, drainer>>

ClosedRecheck ==
    /\ lc = "recheck"
    /\ IF runtime = "closed"
       THEN /\ lc' = "stopEngines"
            /\ st' = [st EXCEPT !["lifecycle"] = "find"]
       ELSE /\ lc' = "next"
            /\ UNCHANGED st
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, thread, session, dc, stopping, drainer>>

RunNext ==
    /\ lc = "next" \/ (lc = "idle" /\ queuedStop)
    /\ IF queuedStop
       THEN /\ queuedStop' = FALSE
            /\ lc' = "stopEngines"
            /\ st' = [st EXCEPT !["lifecycle"] = "find"]
       ELSE /\ lc' = "idle"
            /\ UNCHANGED <<queuedStop, st>>
    /\ UNCHANGED <<runtime, stopSubmitted, registry, running, thread, session, dc, stopping, drainer>>

EngineOpens ==
    /\ thread = "alive"
    /\ running
    /\ session = "none"
    /\ session' = "open"
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, thread, lc, dc, st, stopping, drainer>>

EngineEnds ==
    /\ thread = "alive"
    /\ ~running
    /\ thread' = "ended"
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, session, lc, dc, st, stopping, drainer>>

StopEnginesFinds(t) ==
    /\ st[t] = "find"
    /\ IF registry
       THEN /\ st' = [st EXCEPT ![t] = "cas"]
            /\ UNCHANGED <<lc, dc>>
       ELSE /\ st' = [st EXCEPT ![t] = "idle"]
            /\ Return(t)
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, thread, session, stopping, drainer>>

StopAllCas(t) ==
    /\ st[t] = "cas"
    /\ stopping' = [stopping EXCEPT ![t] = running]
    /\ running' = FALSE
    /\ st' = [st EXCEPT ![t] = IF running THEN "join" ELSE "dissoc"]
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, thread, session, lc, dc, drainer>>

JoinEnds(t) ==
    /\ st[t] = "join"
    /\ thread = "ended"
    /\ st' = [st EXCEPT ![t] = "close"]
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, thread, session, lc, dc, stopping, drainer>>

JoinGivesUp(t) ==
    /\ st[t] = "join"
    /\ thread # "ended"
    /\ st' = [st EXCEPT ![t] = "close"]
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, thread, session, lc, dc, stopping, drainer>>

CloseClearsSession(t) ==
    /\ st[t] = "close"
    /\ session' = IF session = "open" THEN "closing" ELSE session
    /\ st' = [st EXCEPT ![t] = "closeWait"]
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, thread, lc, dc, stopping, drainer>>

CloseWaitEnds(t) ==
    /\ st[t] = "closeWait"
    /\ st' = [st EXCEPT ![t] = "dissoc"]
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, thread, session, lc, dc, stopping, drainer>>

StopEnginesDissoc(t) ==
    /\ st[t] = "dissoc"
    /\ registry' = (registry /\ ~(stopping[t] \/ ~running))
    /\ st' = [st EXCEPT ![t] = "idle"]
    /\ Return(t)
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, running, thread, session, stopping, drainer>>

DrainCloses ==
    /\ dc = "idle"
    /\ runtime' = "closed"
    /\ queuedStop' = FALSE
    /\ dc' = "wait"
    /\ UNCHANGED <<stopSubmitted, registry, running, thread, session, lc, st, stopping, drainer>>

LifecycleWaits == ~interrupted /\ st["lifecycle"] \in {"join", "closeWait"}

DrainWaitEnds ==
    /\ dc \in {"wait", "lastWait"}
    /\ lc = "idle"
    /\ dc' = "stop"
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, thread, session, lc, st, stopping, drainer>>

DrainWaitGivesUp ==
    /\ dc \in {"wait", "lastWait"}
    /\ lc # "idle"
    /\ (dc = "wait" /\ firstWaitEnds) \/ LifecycleWaits
    /\ dc' = IF dc = "wait" THEN "lastWait" ELSE "stop"
    /\ interrupted' = TRUE
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, thread, session, lc, st, stopping,
                   firstWaitEnds>>

DrainStops ==
    /\ dc = "stop"
    /\ dc' = "stopEngines"
    /\ st' = [st EXCEPT !["drain"] = "find"]
    /\ UNCHANGED <<runtime, queuedStop, stopSubmitted, registry, running, thread, session, lc, stopping, drainer>>

Next ==
    \/ SubmitStop
    \/ SyncSeesOpen \/ SyncSeesClosed \/ RegisterEngine \/ StartEngine \/ ClosedRecheck \/ RunNext
    \/ EngineOpens \/ EngineEnds
    \/ \E t \in Stoppers :
          \/ StopEnginesFinds(t) \/ StopAllCas(t) \/ JoinEnds(t) \/ JoinGivesUp(t)
          \/ CloseClearsSession(t) \/ CloseWaitEnds(t) \/ StopEnginesDissoc(t)
    \/ DrainCloses \/ DrainWaitEnds \/ DrainWaitGivesUp \/ DrainStops

Spec == Init /\ [][Next]_vars

NothingRunsAfterDrain == dc = "returned" => ~running

NoSessionOpenAfterDrain == dc = "returned" => session # "open"
====
