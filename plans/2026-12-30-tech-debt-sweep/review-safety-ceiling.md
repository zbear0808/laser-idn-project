# Safety review: the ceiling walk (`8e067cc60`), lens: correctness

Read at `47950b0ad`, branch `tech-debt-sweep/integration`; the test file is the same there as at `8e067cc60`. *Ran* means one JVM on a scratch probe (`/tmp/rsc/p.clj`, macOS arm64) that loads the test namespace and, beside it, the old `first-failing-case` and `check-cases` from `8e067cc60^`.

**Result:** it only tightens. No blocker, no should-fix, two nits.

## Does it only tighten?

| Claim | Result | How |
|---|---|---|
| Every run that failed still fails | Yes | *Read*: the old code failed when a case was found **and** the replay failed; the new one fails when a case is found. *Ran*: a check that always fails, and one that fails on any chain with Intensity, give 3 failures in both |
| A clean run is unchanged | Yes | *Ran*: no reports from either, with a check that never fails and with the real "as the chain drew it" check. The namespace is green: 8 tests, 51 assertions |
| No expected value, tolerance, seed or trial count moved | Yes | *Ran*: comparing every top-level form, only `ns`, `first-failing-case`, `check-cases` and the new test differ. The branch doesn't touch `walk.clj` |
| A failure that doesn't replay now fails, and says what it was | Yes | *Ran*, below |

A check that fails once, on its 38th call. Old: `[:pass]`. New: `[:fail]`, with

```
CEILING_FUZZ_SEED=20261223, trial 37: ONCE38
brightness 0.05, zone {:limit [-0.7 -0.8 0.6 0.9]}, chain [… the whole chain …]
it didn't fail again when replayed
```

The new test goes red without the fix: the old code reports `:pass`, where it wants `[:fail]`.

## Do the first call and the replay cover different things?

Yes. *Ran*, counting lookups of remembered params over the three default seeds, 100 chains each:

| Call | "As the chain drew it" | "As sent" |
|---|---|---|
| First | 558 misses | 558 hits |
| Shrinker's replay | 558 hits | 558 hits |
| Replay on copies of the chain | 558 misses | 558 hits |

So only the first call compares fresh params with remembered ones. The replay compares remembered with remembered.

**It matters with the real check.** *Ran*, with a fault put into the real `remember-setup!` (a remembered `:amount` is 10 % off): all three seeds find it. The old walk gives 3 passes, the new one 3 failures. This is a stronger case than verify-e's stand-in, because the fault is in the app's own cache.

RGB Curves has a second memory, its lookup tables (`src/laser_show/animation/effects/calibration.clj:31-43`), found by value and not by identity. *Read*: it warms the same way, and copying the chain doesn't reset it.

## Findings

1. **Nit: a fault in remembered params is never shrunk, and the message can mislead.** `test/laser_show/backend/test_pattern_ceiling_test.clj:182` replays the same instances, so such a fault prints "it didn't fail again when replayed" and reads as flaky. It isn't: the same seed makes new instances and finds it again. *Fix:* replay on copies, `#(problem zone brightness (walk/postwalk identity %))` with `clojure.walk` under another alias, since `walk` is taken. *Ran*: with the fault above, all three seeds then fail again on replay. Optional, and it only improves the message.
2. **Nit, not new: a check that throws while shrinking loses the case.** Same file, `:182`: the shrinker runs before `is`, so the exception ends the test without the seed, chain or first problem. *Ran*: old and new both throw. It is still red, so nothing is hidden.

The new test checks the problem's text but not the seed or the chain. I don't count that as a finding: losing them couldn't make the walk pass.

## Not covered here

- D9's model check and the other reviewers' lenses.
- Cost: the commit has no `src/` change, so there is no per-frame cost.
- I didn't run a 200-seed sweep. The stricter walk could go red there on something the old one hid; that would be a real finding, to stop and report.

VERDICT: land
