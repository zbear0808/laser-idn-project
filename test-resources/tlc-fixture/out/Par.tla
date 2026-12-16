---- MODULE Par ----
EXTENDS Naturals
Threads == 1..2
VARIABLES pc, rec
Init == pc = [t \in Threads |-> "a"] /\ rec = [n |-> 0, tag |-> "x"]
Step(t) == pc[t] = "a" /\ pc' = [pc EXCEPT ![t] = "b"] /\ rec' = [rec EXCEPT !.n = @ + 1]
Next == \E t \in Threads : Step(t)
Few == rec.n < 2
Zero == rec.n # 0
====
