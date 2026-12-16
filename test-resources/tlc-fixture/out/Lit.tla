---- MODULE Lit ----
EXTENDS Naturals
CONSTANT Message
VARIABLE n
Init == n = 0
Next == n < 2 /\ n' = n + 1
PreserveMessage == n > 1 => Message # "(*stage*)"
Small == n < 1
====
