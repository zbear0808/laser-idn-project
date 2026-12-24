# Wave 3, calibration lane: review of structure and tests

Read at `43071bbe`, diff `c9fbfdb4..43071bbe`. Lens: structure, tests, pin, cost, docs, trailers. Probes ran in a clone in `/tmp`, on macOS arm64.

**Verdict: LAND AFTER FIXES.** No blocker, and nothing wrong in the light the code sends. Two should-fix (S1, S2) and five nits.

## Should-fix

### S1. Nothing asks for a safety review when the new safety code is removed
`scripts/check-trailers:65-66`, `AGENTS.md:147`. *Ran.*

- **What's wrong:** D11 and D12 live in `hold-to-ceiling`, `test-pattern-frame`, `run-chain`, `calibrate` and `apply-projector-effects`. Neither the script's patterns nor AGENTS.md's list of safety-stage files names any of them. The `multi_engine.clj` pattern matches `guard-safety`, `projector-frame` and `clamp-brightness` only.
- **Evidence:** in the clone I made two commits without a trailer. One dropped the `hold-to-ceiling` call from `test-pattern-frame`. The other made `apply-projector-effects` give the uncalibrated frame on a failure again. `check-trailers` warned about neither. It did warn about edits to `above-ceiling-at?` and to the lowering line, because those lines name `max-brightness`.
- **Why it matters:** undoing either approved change lets light back with no safety warning. The tests still go red (table below), so this is the second guard, not the only one.
- **Fix:** add `hold-to-ceiling|test-pattern-frame|run-chain|chain-failed|calibrate|apply-projector-effects` to the `multi_engine.clj` pattern and `hold-to-ceiling|above-ceiling` to the `test_pattern.clj` one. Name them in AGENTS.md § Safety Stage, Files.

### S2. The ceiling test's one-seed run fails on good code for some seeds
`test/laser_show/backend/test_pattern_ceiling_test.clj:186,199,233`. *Ran.*

- **What's wrong:** each walk ends with `(is (< 20 @count))`, a fixed number, whatever the number of seeds. One seed has 60 trials, and as few as 16 of them lift the pattern.
- **Evidence:** `CEILING_FUZZ_SEED=5` on this commit gives 1 failure, `(not (< 20 19))` at line 233. Counting the generator alone over seeds 1 to 40, seeds 5, 11, 30 and 33 have 20 or fewer lifting chains. The other two counters never went under 27 and 52.
- **Why it matters:** the docstring and every failure message tell the reader to run one seed. With some seeds, a fixed bug still looks red. On a real failure the walk also stops at its first bad case, so the count can fail as well. The default seeds and a 200-seed sweep aren't affected.
- **Fix:** scale it, for example `(< (* 5 (count ceiling-seeds)) @lifted)`, or check the counts only when no case failed. The assertion is in a safety test but limits only the generator's reach, so it loosens nothing about light. Say so in the `Safety-reviewed` trailer.

## Nits

- **N1.** `AGENTS.md:185` still says "exit 0 today (FS1 to FS5 are fixed)" and lists only an unreadable zone and an unknown effect as dark. `SKILL.md:21` now says FS1 to FS7. Add the failed chain and the ceiling. *Read.*
- **N2.** `SKILL.md`, step table, `EditChain`: its Covers cell is still "P2b, P4", though its new kinds (lifts, can't be read, throws as a whole) are what P2c and P5 are about. *Read.*
- **N3.** `test_pattern_ceiling_test.clj:2-6`: the docstring breaks in the middle of "for 1 to / n". Rewrap it. *Read.*
- **N4.** `test_pattern_ceiling_test.clj`: `projector-ctx` and `item` are copies of `tp-context` and `tp-instance` in `test_pattern_pin_test.clj:88,44`. They agree today. Move them to a test helper when a third test needs them. *Read.*
- **N5.** `test_pattern.clj:63-66`: `above-ceiling-at?` looks at every double and finds the colours with `(rem i 5)`. The neighbours (`fit_guard.clj:198-202`, `frame_rules.clj`) step by point with `(* 5 i)`. It is correct, only unlike them. *Read.*

## Does each new test fail for the change it guards? (*Ran*)

Each source change was made in the running JVM, over the four test namespaces. All four are green without one.

| Source change | Tests that went red |
|---|---|
| No hold | never-above-the-ceiling, held-to-half-power, lowers-only-what-is-above, the pin (12 cases) |
| The hold lowers `##Inf` too | never-above, no-finite-number-lights-nothing, lowers-only |
| The hold dims the whole colour | never-above, lowers-only, the pin |
| The hold skips blue | never-above, held-to-half-power, lowers-only |
| The hold is at 0.51 | never-above, held-to-half-power, lowers-only, the pin |
| The hold raises lower channels to 0.5 | never-above, under-the-ceiling-as-drawn, no-finite-number, lowers-only, the pin |
| A show is held too | a-show-is-sent-as-its-chain-drew-it |
| A failed chain's show is sent uncalibrated | throws-darkens-the-laser, leaves-the-other-lasers-alone |
| The pattern's outline stays lit on a failure | throws-darkens-the-laser |
| `report-skips!` also runs after a failure | throws-darkens-the-laser |
| The failure isn't reported | throws-darkens-the-laser |

`a-chain-that-gives-no-points-leaves-the-outline-test` guards against reading nil or `[]` from the chain as a failure (*Read*; no probe made).

## The generator's reach (*Ran*)

Default seeds, 180 trials:
- 70 chains lift a channel above 0.5, 69 of them to a finite value. 64 would reach the wire above 0.5 without the hold.
- 30 of those 64 use no add-on effect: curves in 23, Color Filter in 9, Intensity in 6 (a chain can have several).
- 110 chains stay under the ceiling. 45 of those are empty, so 65 test "sent as drawn" with a chain.
- No random chain throws as a whole. The two fixed chains in `calibration_dark_test.clj` cover D12.

## The pin (*Ran*)

- 1,090 cases before and after, with the same keys. 12 values changed: `:curves-and-pin` at six brightnesses (just under 0.5, 0.5, just over, 1.0, 1e9, 3), in two zones.
- With the hold taken out, all 1,090 match the old file. The hold changed a frame in exactly 12 calls. So the 12 are the cases D11 must change.
- No expected value or tolerance was loosened: the test's code is untouched, and point counts, metadata and reports are the same in all 12.
- The file's docstring asks for the owner's yes for a new golden. D11 can't be built without these 12, so I read that yes as covering them. The integrator should confirm it, as the as-built note asks.

## Cost

- **Scorecard:** no baseline changed (*Read*). The as-built note has the four `projector-frame*` rows the same before and after. I didn't run it. The show's path gains no allocation in the source: one more `identical?` and one more call.
- **Test pattern:** my probe, bytes a frame with escape analysis off: 69,464 with and without the hold when nothing is above, and 85,112 when lifted. The 15,648 more is one copy of the grid, the same difference as the note's (*Ran*).
- **Time:** *unverified*, left to the integrator.

## Structure, docs, trailers

- `calibrate` gives its two callers the `chain-failed` marker, and both check it. The pattern needs it to darken its outline. A caller that forgot would throw inside `guard-safety` and go dark. No change asked.
- No new `or` default, pass-through, dependency or file near 1,000 lines. kondo is clean on the five changed Clojure files under `src` and `test` (*Ran*).
- README's "never above half power, whatever the calibration" is right for both controls it follows. Its "sends dark when a stage fails" is now true of calibration too. `FORMAL_VERIFICATION.md`'s P2c and P5 match the code. The `multi_engine.clj` line numbers in the step table are right (*Read*).
- **Trailers:** all six commits that touch the stage, its tests or its model have `Safety-reviewed` with the owner's yes and the D numbers. The other two (`436f87ee`, `43071bbe`) change the model's sync line and the note, and need none. `check-trailers` finds nothing missing (*Ran*). It warns that `verify-output-lifecycle` is behind `docs/OUTPUT_DRIVERS.md`, which this diff doesn't touch.

## Not run

TLC, the 200-seed sweep, the scorecard, timing, and the full and UI suites.
