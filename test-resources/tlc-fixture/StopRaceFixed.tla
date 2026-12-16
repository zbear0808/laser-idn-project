---- MODULE StopRaceFixed ----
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
         /\ pc = "check"
         /\ session' = "closed"
         /\ UNCHANGED <<running, pc, badSend>>

Next == Check \/ Send \/ Stop \/ Close

NoSendAfterClose == ~badSend
====
