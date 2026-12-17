---- MODULE Wide ----
EXTENDS Naturals
VARIABLES log, n
Init == log = [i \in 1..4 |-> [step |-> i, said |-> "a long string value to make TLC wrap"]] /\ n = 0
Tick == n < 1 /\ n' = n + 1 /\ UNCHANGED log
Next == Tick
Small == n < 1
====
