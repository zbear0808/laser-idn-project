---- MODULE OutputEngine ----
EXTENDS Naturals

CONSTANTS MaxSessions, MaxLitFrames, DARK_FRAMES

Sessions == 1..MaxSessions

VARIABLES running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
          spc, ss, loopSent, threw, dead, i, opens, litFrames,
          lpc, joinGaveUp,
          tpc, ts,
          closeThreads, closes, stopClosed,
          reopened, sent, lit, darkRun, tailThrew, tailFate,
          broken, tailDeadline, lpc2

streaming == <<spc, ss, loopSent, threw, dead, i, opens, litFrames>>
sends == <<sent, lit, darkRun, tailThrew, tailFate>>
vars == <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
          streaming, lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed,
          reopened, sends, broken, tailDeadline, lpc2>>

Called(s, tag) ==
    broken \cup (IF closes[s] > 0 THEN {tag} ELSE {})
           \cup (IF reopened[s] THEN {"C-8"} ELSE {})

Sent(s, isLit) ==
    /\ sent' = [sent EXCEPT ![s] = TRUE]
    /\ lit' = [lit EXCEPT ![s] = lit[s] \/ isLit]
    /\ darkRun' = [darkRun EXCEPT ![s] = IF isLit THEN 0
                                         ELSE IF darkRun[s] < DARK_FRAMES THEN darkRun[s] + 1
                                         ELSE DARK_FRAMES]

StartClose(s) == closeThreads' = [closeThreads EXCEPT ![s] = closeThreads[s] + 1]

Init ==
    /\ running = TRUE
    /\ session = 0
    /\ stopDeadline = 0
    /\ pastCutoff = FALSE
    /\ pastLateBy = FALSE
    /\ pastDeadline = FALSE
    /\ buffered \in BOOLEAN
    /\ devicePaced \in IF buffered THEN {FALSE} ELSE BOOLEAN
    /\ hasInfo \in BOOLEAN
    /\ spc = "open"
    /\ ss = 0
    /\ loopSent = FALSE
    /\ threw = "no"
    /\ dead = "no"
    /\ i = 0
    /\ opens = 0
    /\ litFrames = 0
    /\ lpc = "stop"
    /\ joinGaveUp = FALSE
    /\ tpc = "poll"
    /\ ts = 0
    /\ closeThreads = [s \in Sessions |-> 0]
    /\ closes = [s \in Sessions |-> 0]
    /\ stopClosed = [s \in Sessions |-> FALSE]
    /\ reopened = [s \in Sessions |-> FALSE]
    /\ sent = [s \in Sessions |-> FALSE]
    /\ lit = [s \in Sessions |-> FALSE]
    /\ darkRun = [s \in Sessions |-> 0]
    /\ tailThrew = [s \in Sessions |-> FALSE]
    /\ tailFate = [s \in Sessions |-> "none"]
    /\ broken = {}
    /\ tailDeadline = 0
    /\ lpc2 = "stop"

OpenSeesRunning ==
    /\ spc = "open"
    /\ running
    /\ spc' = "opening"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

OpenSeesStopped ==
    /\ spc = "open"
    /\ ~running
    /\ spc' = "ended"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

OpenReturns ==
    /\ spc = "opening"
    /\ opens < MaxSessions
    /\ opens' = opens + 1
    /\ session' = opens + 1
    /\ ss' = opens + 1
    /\ spc' = IF hasInfo THEN "info" ELSE "opened"
    /\ UNCHANGED <<running, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   loopSent, threw, dead, i, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

SessionInfoCall ==
    /\ spc = "info"
    /\ broken' = Called(ss, "C-3 info")
    /\ spc' = "infoCall"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, tailDeadline, lpc2>>

SessionInfoReturns ==
    /\ spc = "infoCall"
    /\ spc' = "opened"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

OpenRechecks ==
    /\ spc = "opened"
    /\ IF running
       THEN /\ spc' = "loop"
            /\ loopSent' = FALSE
            /\ threw' = "no"
            /\ dead' = "no"
            /\ UNCHANGED <<session, closeThreads>>
       ELSE /\ spc' = "ended"
            /\ IF session = ss
               THEN /\ session' = 0
                    /\ StartClose(ss)
               ELSE UNCHANGED <<session, closeThreads>>
            /\ UNCHANGED <<loopSent, threw, dead>>
    /\ UNCHANGED <<running, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

LoopSeesRunning ==
    /\ spc = "loop"
    /\ ~buffered
    /\ running
    /\ dead = "no"
    /\ litFrames < MaxLitFrames
    /\ spc' = IF devicePaced THEN "ready" ELSE "frame"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

PullSeesRunning ==
    /\ spc = "loop"
    /\ buffered
    /\ running
    /\ dead = "no"
    /\ litFrames < MaxLitFrames
    /\ spc' = "bufferState"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

LoopBufferState ==
    /\ spc = "bufferState"
    /\ broken' = Called(ss, "C-3 pull")
    /\ spc' = "bufferStateCall"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, tailDeadline, lpc2>>

BufferStateReturns ==
    /\ spc = "bufferStateCall"
    /\ \E next \in {"frame", "loop"} : spc' = next
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

LoopBufferStateThrows ==
    /\ spc = "bufferStateCall"
    /\ threw' = "buffer"
    /\ \E asksReopen \in BOOLEAN :
          /\ reopened' = [reopened EXCEPT ![ss] = reopened[ss] \/ asksReopen]
          /\ spc' = IF asksReopen THEN "take" ELSE IF running THEN "onError" ELSE "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, sends, broken, tailDeadline, lpc2>>

LoopEnds ==
    /\ spc = "loop"
    /\ ~running \/ dead # "no"
    /\ spc' = IF dead # "no" THEN "drop"
              ELSE IF loopSent THEN "tail"
              ELSE "ended"
    /\ tailFate' = IF dead # "no" THEN tailFate
                   ELSE [tailFate EXCEPT ![ss] = IF threw # "no" THEN threw
                                                 ELSE IF loopSent THEN "tail"
                                                 ELSE "none"]
    /\ tailDeadline' = IF dead = "no" /\ loopSent THEN stopDeadline ELSE tailDeadline
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   sent, lit, darkRun, tailThrew, broken, lpc2>>

LoopReady ==
    /\ spc = "ready"
    /\ broken' = Called(ss, "C-3 loop")
    /\ spc' = "readyCall"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, tailDeadline, lpc2>>

LoopReadyReturns ==
    /\ spc = "readyCall"
    /\ \E ready \in BOOLEAN : spc' = IF ready THEN "frame" ELSE "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

LoopReadyThrows ==
    /\ spc = "readyCall"
    /\ threw' = "ready"
    /\ \E asksReopen \in BOOLEAN :
          /\ reopened' = [reopened EXCEPT ![ss] = reopened[ss] \/ asksReopen]
          /\ spc' = IF asksReopen THEN "take" ELSE IF running THEN "onError" ELSE "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, sends, broken, tailDeadline, lpc2>>

SendSeesRunning ==
    /\ spc = "frame"
    /\ running
    /\ loopSent' = TRUE
    /\ spc' = "send"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

SendLit ==
    /\ spc = "send"
    /\ broken' = Called(ss, "C-3 loop")
    /\ Sent(ss, TRUE)
    /\ litFrames' = litFrames + 1
    /\ spc' = "sending"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   tailThrew, tailFate, tailDeadline, lpc2>>

SendSkipped ==
    /\ spc = "frame"
    /\ ~running \/ buffered
    /\ loopSent' = TRUE
    /\ spc' = "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

SendReturns ==
    /\ spc = "sending"
    /\ threw' = "no"
    /\ spc' = "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   sends, broken, tailDeadline, lpc2>>

SendThrows ==
    /\ spc = "sending"
    /\ threw' = "send"
    /\ spc' = IF running THEN "onError" ELSE "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   sends, broken, tailDeadline, lpc2>>

SendThrowsReopen ==
    /\ spc = "sending"
    /\ threw' = "send"
    /\ reopened' = [reopened EXCEPT ![ss] = TRUE]
    /\ spc' = "take"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed,
                   sends, broken, tailDeadline, lpc2>>

OnError ==
    /\ spc = "onError"
    /\ broken' = Called(ss, "C-3 loop")
    /\ spc' = "onErrorCall"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, tailDeadline, lpc2>>

OnErrorReturns ==
    /\ spc = "onErrorCall"
    /\ spc' = "recovery"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

TakeSeesRunning ==
    /\ spc = "take"
    /\ running
    /\ spc' = "takeCas"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

TakeLeaves ==
    /\ spc = "take"
    /\ ~running
    /\ dead' = "left"
    /\ spc' = "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

TakeSession ==
    /\ spc = "takeCas"
    /\ IF session = ss
       THEN /\ session' = 0
            /\ dead' = "taken"
       ELSE /\ dead' = "left"
            /\ UNCHANGED session
    /\ spc' = "loop"
    /\ UNCHANGED <<running, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

RecoverySeesRunning ==
    /\ spc = "recovery"
    /\ running
    /\ spc' = "recoverySend"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

RecoverySkipped ==
    /\ spc = "recovery"
    /\ ~running
    /\ spc' = "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

SendRecovery ==
    /\ spc = "recoverySend"
    /\ broken' = Called(ss, "C-3 loop")
    /\ Sent(ss, FALSE)
    /\ spc' = "recoverySending"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   tailThrew, tailFate, tailDeadline, lpc2>>

SendRecoveryReturns ==
    /\ spc = "recoverySending"
    /\ \E outcome \in {"ok", "throws", "throwsReopen"} :
          /\ threw' = IF outcome = "ok" THEN "no" ELSE "send"
          /\ reopened' = [reopened EXCEPT ![ss] = reopened[ss] \/ outcome = "throwsReopen"]
          /\ spc' = IF outcome = "throwsReopen" THEN "take" ELSE "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, sends, broken, tailDeadline, lpc2>>

DropSession ==
    /\ spc = "drop"
    /\ IF dead = "taken"
       THEN StartClose(ss)
       ELSE UNCHANGED closeThreads
    /\ spc' = "open"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

InTime == IF tailDeadline = 1 THEN ~pastCutoff ELSE tailDeadline = 2

LateInTime == IF tailDeadline = 1 THEN ~pastLateBy ELSE tailDeadline = 2

TailInTime ==
    /\ spc = "tail"
    /\ i < DARK_FRAMES
    /\ InTime
    /\ session = ss
    /\ spc' = IF devicePaced THEN "darkReady" ELSE "dark"
    /\ tailFate' = [tailFate EXCEPT ![ss] = "inTime"]
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   sent, lit, darkRun, tailThrew, broken, tailDeadline, lpc2>>

TailEnds ==
    /\ spc = "tail"
    /\ i = DARK_FRAMES \/ session # ss \/ (~InTime /\ (i > 0 \/ ~LateInTime))
    /\ spc' = "ended"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

TailLate ==
    /\ spc = "tail"
    /\ i = 0
    /\ ~InTime
    /\ LateInTime
    /\ session = ss
    /\ spc' = IF devicePaced THEN "lateReady" ELSE "lateDark"
    /\ tailFate' = [tailFate EXCEPT ![ss] = "inTime"]
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   sent, lit, darkRun, tailThrew, broken, tailDeadline, lpc2>>

LateReady ==
    /\ spc = "lateReady"
    /\ broken' = Called(ss, "C-3 late")
    /\ spc' = "lateReadyCall"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, tailDeadline, lpc2>>

LateReadyReturns ==
    /\ spc = "lateReadyCall"
    /\ \E ready \in BOOLEAN : spc' = IF ready /\ LateInTime /\ session = ss THEN "lateDark" ELSE "ended"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

DarkReady ==
    /\ spc = "darkReady"
    /\ broken' = Called(ss, "C-3 tail")
    /\ spc' = "darkReadyCall"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, tailDeadline, lpc2>>

DarkReadyReturns ==
    /\ spc = "darkReadyCall"
    /\ \E ready \in BOOLEAN :
          /\ spc' = IF ready THEN "dark" ELSE "tail"
          /\ i' = IF ready THEN i ELSE i + 1
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

SendDark ==
    /\ spc \in {"dark", "lateDark"}
    /\ broken' = Called(ss, IF spc = "lateDark" THEN "C-3 late" ELSE "C-3 tail")
    /\ Sent(ss, FALSE)
    /\ spc' = "darkSending"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   tailThrew, tailFate, tailDeadline, lpc2>>

SendDarkReturns ==
    /\ spc = "darkSending"
    /\ i' = i + 1
    /\ spc' = "tail"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   sends, broken, tailDeadline, lpc2>>

SendDarkThrows ==
    /\ spc = "darkSending"
    /\ tailThrew' = [tailThrew EXCEPT ![ss] = TRUE]
    /\ \E asksReopen \in BOOLEAN :
          reopened' = [reopened EXCEPT ![ss] = reopened[ss] \/ asksReopen]
    /\ spc' = "ended"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, loopSent, threw, dead, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed,
                   sent, lit, darkRun, tailFate, broken, tailDeadline, lpc2>>

StopSetsDeadline ==
    /\ lpc = "stop"
    /\ stopDeadline' = IF running THEN 1 ELSE stopDeadline
    /\ lpc' = "cas"
    /\ UNCHANGED <<running, session, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

StopClearsRunning ==
    /\ lpc = "cas"
    /\ running
    /\ running' = FALSE
    /\ lpc' = "join"
    /\ UNCHANGED <<session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

JoinEnds ==
    /\ lpc = "join"
    /\ spc = "ended"
    /\ ~pastDeadline
    /\ lpc' = "close"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

JoinTimesOut ==
    /\ lpc = "join"
    /\ pastDeadline
    /\ joinGaveUp' = TRUE
    /\ lpc' = "close"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

CloseClearsSession ==
    /\ lpc = "close"
    /\ session' = 0
    /\ IF session # 0
       THEN /\ StartClose(session)
            /\ stopClosed' = [stopClosed EXCEPT ![session] = TRUE]
       ELSE UNCHANGED <<closeThreads, stopClosed>>
    /\ lpc' = "stopped"
    /\ UNCHANGED <<running, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   joinGaveUp, tpc, ts, closes, reopened, sends, broken, tailDeadline, lpc2>>

StopAgain ==
    /\ lpc2 = "stop"
    /\ lpc \notin {"stop", "cas"}
    /\ stopDeadline' = IF running THEN 2 ELSE stopDeadline
    /\ lpc2' = "done"
    /\ UNCHANGED <<running, session, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline>>

Gap == spc \in {"lateReady", "lateDark"}

Steady ==
    \/ spc \in {"info", "opened", "ready", "bufferState", "send", "onError", "take", "takeCas", "recoverySend", "drop", "darkReady", "dark"}
    \/ spc = "tail" /\ tailDeadline # 2
    \/ spc \in {"open", "loop", "recovery"} /\ ~running
    \/ lpc \in {"cas", "close"}
    \/ lpc = "join" /\ spc = "ended"
    \/ tpc # "poll"

Busy == Steady \/ Gap

PassCutoff ==
    /\ lpc # "stop"
    /\ ~pastCutoff
    /\ ~Busy
    /\ pastCutoff' = TRUE
    /\ UNCHANGED <<running, session, stopDeadline, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

PassLateBy ==
    /\ pastCutoff
    /\ ~pastLateBy
    /\ ~pastDeadline
    /\ ~Steady
    /\ pastLateBy' = TRUE
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

PassDeadline ==
    /\ pastCutoff
    /\ ~pastDeadline
    /\ ~Busy
    /\ pastDeadline' = TRUE
    /\ pastLateBy' = TRUE
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

DriverClose ==
    \E s \in Sessions :
       /\ closeThreads[s] > 0
       /\ closeThreads' = [closeThreads EXCEPT ![s] = closeThreads[s] - 1]
       /\ closes' = [closes EXCEPT ![s] = closes[s] + 1]
       /\ broken' = IF closes[s] > 0 THEN broken \cup {"C-4"} ELSE broken
       /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                      lpc, joinGaveUp, tpc, ts, stopClosed, reopened, sends, tailDeadline, lpc2>>

StatusReadsSession ==
    /\ tpc = "poll"
    /\ ts' = session
    /\ tpc' = "read"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

StatusSeesRunning ==
    /\ tpc = "read"
    /\ ts # 0
    /\ running
    /\ tpc' = "call"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

StatusSkips ==
    /\ tpc = "read"
    /\ ts = 0 \/ ~running
    /\ tpc' = "poll"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, ts, closeThreads, closes, stopClosed, reopened, sends, broken, tailDeadline, lpc2>>

StatusCall ==
    /\ tpc = "call"
    /\ broken' = Called(ts, "C-3 :status")
    /\ tpc' = "poll"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastLateBy, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, ts, closeThreads, closes, stopClosed, reopened, sends, tailDeadline, lpc2>>

Next ==
    \/ OpenSeesRunning \/ OpenSeesStopped \/ OpenReturns \/ SessionInfoCall \/ SessionInfoReturns \/ OpenRechecks
    \/ LoopSeesRunning \/ LoopEnds \/ LoopReady \/ LoopReadyReturns \/ LoopReadyThrows
    \/ PullSeesRunning \/ LoopBufferState \/ BufferStateReturns \/ LoopBufferStateThrows
    \/ SendSeesRunning \/ SendSkipped \/ SendLit \/ SendReturns \/ SendThrows \/ SendThrowsReopen
    \/ OnError \/ OnErrorReturns \/ TakeSeesRunning \/ TakeLeaves \/ TakeSession \/ RecoverySeesRunning \/ RecoverySkipped \/ SendRecovery \/ SendRecoveryReturns
    \/ DropSession
    \/ TailInTime \/ TailEnds \/ TailLate \/ LateReady \/ LateReadyReturns \/ DarkReady \/ DarkReadyReturns \/ SendDark \/ SendDarkReturns \/ SendDarkThrows
    \/ StopSetsDeadline \/ StopClearsRunning \/ StopAgain
    \/ JoinEnds \/ JoinTimesOut \/ CloseClearsSession
    \/ PassCutoff \/ PassLateBy \/ PassDeadline
    \/ DriverClose
    \/ StatusReadsSession \/ StatusSeesRunning \/ StatusSkips \/ StatusCall

Spec == Init /\ [][Next]_vars

ClosedByStopAfterItsWait(s) ==
    /\ stopClosed[s]
    /\ closes[s] > 0
    /\ ~joinGaveUp
    /\ sent[s]
    /\ ~reopened[s]
    /\ ~tailThrew[s]

DarkBeforeClose ==
    \A s \in Sessions : ClosedByStopAfterItsWait(s) => darkRun[s] >= 1

DarkTailOfThree ==
    \A s \in Sessions : ClosedByStopAfterItsWait(s) => (~lit[s] \/ darkRun[s] >= DARK_FRAMES)

DarkWhen(fate) ==
    \A s \in Sessions : ClosedByStopAfterItsWait(s) /\ tailFate[s] = fate => darkRun[s] >= 1

DarkAfterLateFrame == DarkWhen("tail")

DarkAfterPacedTail == DarkWhen("inTime")

DarkAfterReadyThrew == DarkWhen("ready")

DarkAfterSendThrew == DarkWhen("send")

DarkAfterBufferStateThrew == DarkWhen("buffer")

NoLoopCallAfterClose == "C-3 loop" \notin broken

NoTailCallAfterClose == "C-3 tail" \notin broken

NoLateDarkAfterClose == "C-3 late" \notin broken

NoSessionInfoAfterClose == "C-3 info" \notin broken

NoBufferStateAfterClose == "C-3 pull" \notin broken

NoStatusAfterClose == "C-3 :status" \notin broken

NoCallAfterReopen == "C-8" \notin broken

CloseAtMostOnce == "C-4" \notin broken
====
