---- MODULE PropInv ----
VARIABLE x
Init == x = TRUE
Next == x' = FALSE
Holds == x \in BOOLEAN
AlwaysOK == []x
====
