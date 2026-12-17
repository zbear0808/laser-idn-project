---- MODULE OutputEngine ----
EXTENDS Naturals

CONSTANTS MaxSessions, MaxLitFrames, DARK_FRAMES

Sessions == 1..MaxSessions

VARIABLES running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
          spc, ss, lastSent, lastThrew, reopen, i, opens, litFrames,
          lpc, joinGaveUp,
          tpc, ts,
          closeThreads, closes, stopClosed,
          reopened, sent, lit, darkRun, tailThrew, tailFate,
          broken

streaming == <<spc, ss, lastSent, lastThrew, reopen, i, opens, litFrames>>
sends == <<sent, lit, darkRun, tailThrew, tailFate>>
vars == <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
          streaming, lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed,
          reopened, sends, broken>>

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
    /\ stopDeadline = FALSE
    /\ pastCutoff = FALSE
    /\ pastDeadline = FALSE
    /\ buffered \in BOOLEAN
    /\ devicePaced \in IF buffered THEN {FALSE} ELSE BOOLEAN
    /\ hasInfo \in BOOLEAN
    /\ spc = "open"
    /\ ss = 0
    /\ lastSent = FALSE
    /\ lastThrew = "no"
    /\ reopen = FALSE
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

OpenSeesRunning ==
    /\ spc = "open"
    /\ running
    /\ spc' = "opening"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

OpenSeesStopped ==
    /\ spc = "open"
    /\ ~running
    /\ spc' = "ended"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

OpenReturns ==
    /\ spc = "opening"
    /\ opens < MaxSessions
    /\ opens' = opens + 1
    /\ session' = opens + 1
    /\ ss' = opens + 1
    /\ spc' = IF hasInfo THEN "info" ELSE "opened"
    /\ UNCHANGED <<running, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   lastSent, lastThrew, reopen, i, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

SessionInfoCall ==
    /\ spc = "info"
    /\ broken' = Called(ss, "C-3 info")
    /\ spc' = "infoCall"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends>>

SessionInfoReturns ==
    /\ spc = "infoCall"
    /\ spc' = "opened"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

OpenRechecks ==
    /\ spc = "opened"
    /\ IF running
       THEN /\ spc' = "loop"
            /\ lastSent' = FALSE
            /\ lastThrew' = "no"
            /\ reopen' = FALSE
            /\ UNCHANGED <<session, closeThreads>>
       ELSE /\ spc' = "ended"
            /\ IF session = ss
               THEN /\ session' = 0
                    /\ StartClose(ss)
               ELSE UNCHANGED <<session, closeThreads>>
            /\ UNCHANGED <<lastSent, lastThrew, reopen>>
    /\ UNCHANGED <<running, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closes, stopClosed, reopened, sends, broken>>

LoopSeesRunning ==
    /\ spc = "loop"
    /\ ~buffered
    /\ running
    /\ ~reopen
    /\ litFrames < MaxLitFrames
    /\ spc' = IF devicePaced THEN "ready" ELSE "frame"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

PullSeesRunning ==
    /\ spc = "loop"
    /\ buffered
    /\ running
    /\ ~reopen
    /\ litFrames < MaxLitFrames
    /\ spc' = "bufferState"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

LoopBufferState ==
    /\ spc = "bufferState"
    /\ broken' = Called(ss, "C-3 pull")
    /\ spc' = "bufferStateCall"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends>>

BufferStateReturns ==
    /\ spc = "bufferStateCall"
    /\ \E next \in {"frame", "loop"} : spc' = next
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

LoopBufferStateThrows ==
    /\ spc = "bufferStateCall"
    /\ lastThrew' = "buffer"
    /\ \E asksReopen \in BOOLEAN :
          /\ reopened' = [reopened EXCEPT ![ss] = reopened[ss] \/ asksReopen]
          /\ reopen' = (running /\ asksReopen)
          /\ spc' = IF running /\ ~asksReopen THEN "onError" ELSE "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, sends, broken>>

LoopEnds ==
    /\ spc = "loop"
    /\ ~running \/ reopen
    /\ spc' = IF reopen THEN "drop"
              ELSE IF lastSent /\ lastThrew = "no" THEN "tail"
              ELSE "ended"
    /\ tailFate' = IF reopen THEN tailFate
                   ELSE [tailFate EXCEPT ![ss] = IF lastThrew # "no" THEN lastThrew
                                                 ELSE IF lastSent THEN "tail"
                                                 ELSE "none"]
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   sent, lit, darkRun, tailThrew, broken>>

LoopReady ==
    /\ spc = "ready"
    /\ broken' = Called(ss, "C-3 loop")
    /\ spc' = "readyCall"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends>>

LoopReadyReturns ==
    /\ spc = "readyCall"
    /\ \E ready \in BOOLEAN : spc' = IF ready THEN "frame" ELSE "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

LoopReadyThrows ==
    /\ spc = "readyCall"
    /\ lastThrew' = "ready"
    /\ \E asksReopen \in BOOLEAN :
          /\ reopened' = [reopened EXCEPT ![ss] = reopened[ss] \/ asksReopen]
          /\ reopen' = (running /\ asksReopen)
          /\ spc' = IF running /\ ~asksReopen THEN "onError" ELSE "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, sends, broken>>

SendSeesRunning ==
    /\ spc = "frame"
    /\ running
    /\ spc' = "send"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

SendLit ==
    /\ spc = "send"
    /\ broken' = Called(ss, "C-3 loop")
    /\ Sent(ss, TRUE)
    /\ litFrames' = litFrames + 1
    /\ spc' = "sending"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   tailThrew, tailFate>>

SendSkipped ==
    /\ spc = "frame"
    /\ ~running \/ buffered
    /\ spc' = "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

SendReturns ==
    /\ spc = "sending"
    /\ lastSent' = TRUE
    /\ lastThrew' = "no"
    /\ spc' = "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   sends, broken>>

SendThrows ==
    /\ spc = "sending"
    /\ lastThrew' = "send"
    /\ spc' = IF running THEN "onError" ELSE "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   sends, broken>>

SendThrowsReopen ==
    /\ spc = "sending"
    /\ lastThrew' = "send"
    /\ reopened' = [reopened EXCEPT ![ss] = TRUE]
    /\ reopen' = running
    /\ spc' = "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed,
                   sends, broken>>

OnError ==
    /\ spc = "onError"
    /\ broken' = Called(ss, "C-3 loop")
    /\ spc' = "onErrorCall"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends>>

OnErrorReturns ==
    /\ spc = "onErrorCall"
    /\ spc' = "recovery"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

SendRecovery ==
    /\ spc = "recovery"
    /\ broken' = Called(ss, "C-3 loop")
    /\ Sent(ss, FALSE)
    /\ \E outcome \in {"ok", "throws", "throwsReopen"} :
          /\ lastSent' = (lastSent \/ outcome = "ok")
          /\ lastThrew' = IF outcome = "ok" THEN "no" ELSE "send"
          /\ reopen' = (running /\ outcome = "throwsReopen")
          /\ reopened' = [reopened EXCEPT ![ss] = reopened[ss] \/ outcome = "throwsReopen"]
    /\ spc' = "loop"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed,
                   tailThrew, tailFate>>

DropSession ==
    /\ spc = "drop"
    /\ IF session = ss
       THEN /\ session' = 0
            /\ StartClose(ss)
       ELSE UNCHANGED <<session, closeThreads>>
    /\ spc' = "open"
    /\ UNCHANGED <<running, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closes, stopClosed, reopened, sends, broken>>

TailInTime ==
    /\ spc = "tail"
    /\ i < DARK_FRAMES
    /\ ~pastCutoff
    /\ session = ss
    /\ spc' = IF devicePaced THEN "darkReady" ELSE "dark"
    /\ tailFate' = [tailFate EXCEPT ![ss] = "inTime"]
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   sent, lit, darkRun, tailThrew, broken>>

TailEnds ==
    /\ spc = "tail"
    /\ i = DARK_FRAMES \/ pastCutoff \/ session # ss
    /\ spc' = "ended"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

DarkReady ==
    /\ spc = "darkReady"
    /\ broken' = Called(ss, "C-3 tail")
    /\ spc' = "darkReadyCall"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends>>

DarkReadyReturns ==
    /\ spc = "darkReadyCall"
    /\ \E ready \in BOOLEAN :
          /\ spc' = IF ready THEN "dark" ELSE "tail"
          /\ i' = IF ready THEN i ELSE i + 1
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

SendDark ==
    /\ spc = "dark"
    /\ broken' = Called(ss, "C-3 tail")
    /\ Sent(ss, FALSE)
    /\ spc' = "darkSending"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   tailThrew, tailFate>>

SendDarkReturns ==
    /\ spc = "darkSending"
    /\ i' = i + 1
    /\ spc' = "tail"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened,
                   sends, broken>>

SendDarkThrows ==
    /\ spc = "darkSending"
    /\ tailThrew' = [tailThrew EXCEPT ![ss] = TRUE]
    /\ \E asksReopen \in BOOLEAN :
          reopened' = [reopened EXCEPT ![ss] = reopened[ss] \/ asksReopen]
    /\ spc' = "ended"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo,
                   ss, lastSent, lastThrew, reopen, i, opens, litFrames,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed,
                   sent, lit, darkRun, tailFate, broken>>

StopSetsDeadline ==
    /\ lpc = "stop"
    /\ stopDeadline' = TRUE
    /\ lpc' = "cas"
    /\ UNCHANGED <<running, session, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

StopClearsRunning ==
    /\ lpc = "cas"
    /\ running
    /\ running' = FALSE
    /\ lpc' = "join"
    /\ UNCHANGED <<session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

JoinEnds ==
    /\ lpc = "join"
    /\ spc = "ended"
    /\ lpc' = "close"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

JoinTimesOut ==
    /\ lpc = "join"
    /\ spc # "ended"
    /\ pastDeadline
    /\ joinGaveUp' = TRUE
    /\ lpc' = "close"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

CloseClearsSession ==
    /\ lpc = "close"
    /\ session' = 0
    /\ IF session # 0
       THEN /\ StartClose(session)
            /\ stopClosed' = [stopClosed EXCEPT ![session] = TRUE]
       ELSE UNCHANGED <<closeThreads, stopClosed>>
    /\ lpc' = "stopped"
    /\ UNCHANGED <<running, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   joinGaveUp, tpc, ts, closes, reopened, sends, broken>>

Busy ==
    \/ spc \in {"info", "opened", "ready", "bufferState", "send", "onError", "drop", "tail", "darkReady", "dark"}
    \/ spc \in {"open", "loop", "recovery"} /\ ~running
    \/ lpc \in {"cas", "close"}
    \/ tpc # "poll"

PassCutoff ==
    /\ stopDeadline
    /\ ~pastCutoff
    /\ ~Busy
    /\ pastCutoff' = TRUE
    /\ UNCHANGED <<running, session, stopDeadline, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

PassDeadline ==
    /\ pastCutoff
    /\ ~pastDeadline
    /\ ~Busy
    /\ pastDeadline' = TRUE
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, tpc, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

DriverClose ==
    \E s \in Sessions :
       /\ closeThreads[s] > 0
       /\ closeThreads' = [closeThreads EXCEPT ![s] = closeThreads[s] - 1]
       /\ closes' = [closes EXCEPT ![s] = closes[s] + 1]
       /\ broken' = IF closes[s] > 0 THEN broken \cup {"C-4"} ELSE broken
       /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                      lpc, joinGaveUp, tpc, ts, stopClosed, reopened, sends>>

StatusReadsSession ==
    /\ tpc = "poll"
    /\ ts' = session
    /\ tpc' = "read"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, closeThreads, closes, stopClosed, reopened, sends, broken>>

StatusSeesRunning ==
    /\ tpc = "read"
    /\ ts # 0
    /\ running
    /\ tpc' = "call"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

StatusSkips ==
    /\ tpc = "read"
    /\ ts = 0 \/ ~running
    /\ tpc' = "poll"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, ts, closeThreads, closes, stopClosed, reopened, sends, broken>>

StatusCall ==
    /\ tpc = "call"
    /\ broken' = Called(ts, "C-3 :status")
    /\ tpc' = "poll"
    /\ UNCHANGED <<running, session, stopDeadline, pastCutoff, pastDeadline, devicePaced, buffered, hasInfo, streaming,
                   lpc, joinGaveUp, ts, closeThreads, closes, stopClosed, reopened, sends>>

Next ==
    \/ OpenSeesRunning \/ OpenSeesStopped \/ OpenReturns \/ SessionInfoCall \/ SessionInfoReturns \/ OpenRechecks
    \/ LoopSeesRunning \/ LoopEnds \/ LoopReady \/ LoopReadyReturns \/ LoopReadyThrows
    \/ PullSeesRunning \/ LoopBufferState \/ BufferStateReturns \/ LoopBufferStateThrows
    \/ SendSeesRunning \/ SendSkipped \/ SendLit \/ SendReturns \/ SendThrows \/ SendThrowsReopen
    \/ OnError \/ OnErrorReturns \/ SendRecovery \/ DropSession
    \/ TailInTime \/ TailEnds \/ DarkReady \/ DarkReadyReturns \/ SendDark \/ SendDarkReturns \/ SendDarkThrows
    \/ StopSetsDeadline \/ StopClearsRunning
    \/ JoinEnds \/ JoinTimesOut \/ CloseClearsSession
    \/ PassCutoff \/ PassDeadline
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

NoSessionInfoAfterClose == "C-3 info" \notin broken

NoBufferStateAfterClose == "C-3 pull" \notin broken

NoStatusAfterClose == "C-3 :status" \notin broken

NoCallAfterReopen == "C-8" \notin broken

CloseAtMostOnce == "C-4" \notin broken
====
