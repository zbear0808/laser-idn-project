# Verify E: 09 #1, 09 #2, and `region_test` in 09 #5

Read at `23f800e25` (code `120e3daba`), branch `tech-debt-sweep/review`. Paths are under `test/laser_show/` unless they start with another top-level folder. *Ran* means one-shot JVMs on scratch scripts in `/tmp/verify-e.Iilo` (`p.clj`, `q.clj`, `g.clj`), macOS arm64. No suite, walk or sweep was run.

| Finding | Verdict | Severity |
|---|---|---|
| 09 #1 | **Confirmed but overstated**: the mechanism is real, but the finding has only half of it, and its fix would probably have missed seed 59 | Med (was High) |
| 09 #2 | **Confirmed**, and a real kind of fault would be hidden | Med |
| 09 #5, `region_test` never swept | **Confirmed** | Low on its own |

## 09 #1. The output walk's "0x11"

### Proved
- **A check socket can get a fake DAC's port, and the walk's failure follows.** *Ran*, with the real `check-unit` and mock. After 7,784 sockets one had the DAC's port. `check-unit` answered `:silent`, and the DAC recorded `command 0x11: not an IDN-RT command`, seq 1, from its own port.
- **There is a second case, which the finding misses: the socket gets the *other* DAC's port.** The walk has two DACs (`backend/output_runtime_walk_test.clj:271`). *Ran*: check DAC 0 from a socket that has DAC 1's port (7,687 sockets), and DAC 1 records the same 0x11, seq 1, **from DAC 0's port**:

  | Socket has the port of | Check asks | 0x11 lands on | Its source port |
  |---|---|---|---|
  | DAC 0 | DAC 0 | DAC 0 | DAC 0's (its own) |
  | DAC 1 | DAC 0 | DAC 1 | DAC 0's (**not** its own) |

- **The walk makes these checks.** Stream on checks each enabled IDN laser (`src/laser_show/events/handlers/connection.clj:11-17`), and so does a port edit (`src/laser_show/events/handlers/projector.clj:415-417`). Both already did at the commits where seeds 86, 59 and 1 failed (*Read*, `git show`).
- **"Always step 16" is no clue**, as the finding says: the stream rules are read once, after the last step (`:665-667`).

### Only likely
- **That seeds 86, 59 and 1 were this.** The logs don't give the DACs' ports, and nobody can replay the OS's choice of port. The finding's "command, sequence number and place all match" is too strong: only seed 1's note records a sequence number.
- **Seed 59 was probably the second case.** *Ran*: I replayed the step generator of each failing commit (the generator only). In seed 59 there is no `:edit-port`, so every check asked DAC 0, yet the note says "fake DAC 1" got the 0x11. The walk numbers its DACs from 0 (`:620`), so that is the other DAC. This rests on the note copying the walk's number. Seeds 86 and 1 check both DACs, so they could be either case.
- **How often.** Assuming the OS picks evenly from macOS's 16,384 ports, two DACs and about 4 checks a seed give roughly one red 200-seed sweep in ten. That fits what was seen.
- **Linux.** I didn't test whether it hands out a port held on 127.0.0.1. The nightly runs there.

### Severity
Med. It is a false red in a hand sweep on macOS: it costs re-runs and a misleading open plan, and touches no user. Outside the walk it was seen once, in `output-lifecycle-test`.

### The fix
The proposed filter (source port is the DAC's **own**, command 0x11 or 0x13) has three problems:
1. It leaves the second case red. `plans/2026-12-04-tech-debt/09-test-suite.md:15` gives the same incomplete rule.
2. The 0x13 exemption isn't needed. `check-unit` asks for the service map only after it gets the scan reply (`src/laser_show/idn/hello.clj:341-346`), and here that reply is lost.
3. It hides the symptom. The check still answers `:silent`, so a test that expects `:answering` (`idn/hello_test.clj:412-416`) can still fail.

**Better: stop the clash.** Give the fake DAC a port the OS never hands out. Add a `start!` to `test_support/fake_dac.clj` that tries ports in 20000-29999 and tries another when the bind fails. macOS hands out 49152-65535 here (*Ran*, `sysctl`); Linux's default range starts at 32768. `dac/start!` already takes `:port`, so the pinned library and the 0x11 rule stay as they are. Use it in the walk, `with-checked-dac`, `backend/output_lifecycle_test.clj:232`, and the tests that run the real address check. I haven't built it.

If the filter is kept instead, it must accept the port of **any** fake DAC in the test, and only 0x11.

Either way, have the walk's failure print its DACs' ports (`held`, `:633-642`), so the next 0x11 can be settled from the log. Close § 2 of the races plan as "likely cause, fixed", not "proved". **Held by:** `test_support/fake_dac_test.clj`; its abort case already holds that the rules stay strict.

## 09 #2. The ceiling walk can find a failure and pass

### Confirmed
`backend/test_pattern_ceiling_test.clj:180-181` binds the shrinker's `failure` and asserts on that. `walk/shrink` gives `:failure nil` when the replay passes (`test_support/walk.clj:44-45`). *Ran*, the real `check-cases`: a check that always fails gives 3 failures; one that fails once gives **1 pass, 0 failures**.

### It matters more than the finding says
"The check looks deterministic" misses a cache. `src/laser_show/animation/effects.clj:365-411` remembers each effect instance's parameters by identity. In the two test-pattern walks the check first draws the chain with new instances, then sends it with remembered ones. A fault that makes those two differ shows on the first call. The shrinker replays the **same instances**, now remembered, so the fault is gone and the walk passes. *Ran*, with a stand-in fault that shows only on an instance's first use: all 3 seeds found it, and the result was **3 passes**. I know of no such fault today.

### The same mistake elsewhere
None. I read every `walk/shrink` call in the 27 other files, and the reports of the walks that don't shrink. Each asserts on the first failure or calls `(is false …)`. `animation/registry_property_test.clj:338` reads the shrinker's `failure` only to choose what to print.

A smaller relative: `profiling/latency_test.clj:147`, `timeline/recording_walk_test.clj:687`, `rekordbox/damaged_property_test.clj:37`, `vibes/library_test.clj:720` and `input/devices_test.clj:550` do fail, but take the problem's text from the shrinker, so a failure that doesn't replay prints `nil` or nothing for it.

### The fix only tightens
Assert on the case the walk found:
- Every run that fails today still fails, since the shrinker only runs on a case that was found.
- A run that finds nothing is unchanged.
- The only new result is a failure where there was a false pass. No expected value, tolerance, seed or trial count moves.

`first-failing-case` drops the problem's text (`:168-174`), so keep it and print it with the original chain; otherwise a failure that doesn't replay says nothing useful. Shrink inside `(when found …)`: `is` evaluates its message on a pass too.

### What AGENTS.md § Safety Stage needs
- **The file is in the safety stage:** the list ends "and their tests", and `scripts/check-trailers:60` matches `test_pattern`.
- **The owner's yes: not needed.** Tightening is under "Free", and nothing under "Needs the owner's yes" applies.
- **A `Safety-reviewed: <reason>` trailer: add it.** CI warns without one. `76f121a3b` is a tests-only commit that carried one.
- **The landing gate applies as written.** It covers "any change to the safety stage … even … a tightening", and exempts only text-only changes:
  - *Model check:* `clj -M:tlc .agents/skills/verify-safety-stage`. No step of the model changes, so it should come back as recorded.
  - *Review:* several `reviewer` agents, each with its own lens.
  - *Cost:* no `src/` change, so there is no per-frame cost to measure. Say so in the as-built note.
- **For the owner, if this seems too much for a test's assertion:** the rule has no exemption for tests-only changes. Adding one is the owner's call. Until then, land this together with 09 #5's changes to the other safety walks (`animation/safety_test.clj`, `animation/safety_as_before_test.clj`), so the gate runs once. 09 #5 doesn't mention that it meets this gate.

If the walk goes red after the fix, that is a safety test failing: fix the code, or stop and report.

## 09 #5, the claim about `region_test`

**Confirmed.** *Ran*, `scripts/sweep-walks <part> --list` for all five parts: `timeline.region-test` is in none.
- `timeline/region_test.clj:91` reads only `REGION_FUZZ_SEED`. The script looks for `seeds "AREA"` or `getenv "…_SEEDS"` (`scripts/sweep-walks:57`, `:74`).
- "Nothing says so" is right too. The guard in `scripts/sweep_walks_test.sh:21` looks for `_SEEDS` or `/seeds`, so it misses a walk that has only `_SEED`.
- The walk arrived on 2026-12-25 (`7b54c7a83`), two days after the script, and its seed line has not changed since.
- It is the only one that should be swept. `vibes/engine_soak_test.clj:14` also reads only a `_SEED`, but it is a `^:performance` soak of a walk that is swept.

**Fix:** `(doseq [seed (walk/seeds "REGION_FUZZ" [42])] …)` is enough, and doesn't need `walk/check`. Also make the guard's search match `_SEED"`, with the soak test excepted, or the next one is missed the same way. I didn't run other seeds (reviewers don't sweep), so whether they pass is unknown: run them before it lands, or the nightly may go red.
