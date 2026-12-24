# Review: wave 3 calibration lane, the fix round

**Delta:** `90aacc2d..e3d0cacf`; the code before it is `43071bbe`. `multi_engine.clj` is the same at `7a7fce0a`, after the merge of master.

**Verdict: LAND.** No blocker and no should-fix; two nits. The as-built still says the owner's yes to the 12 changed cases of `test_pattern_pin.edn` isn't given. This round doesn't touch that file, but the land needs that yes.

## Findings

### 1. nit · `check-trailers` misses three small functions that the calibration's dark depends on · *Ran*
`scripts/check-trailers:66`; `src/laser_show/backend/multi_engine.clj:56` (`unknown-in`), `:60` (`unknown-calibration`), `:147` (`chain-of`).

- **What's wrong:** in a clone, each of these edits, committed without a trailer, gave no warning:
  - `chain-of` returning nil: a show and the test pattern go out uncalibrated, and a failing chain never runs;
  - `unknown-in` or `unknown-calibration` finding nothing: the pattern's outline lights under an unknown effect again (FS1).
- **Why it matters:** it is the same kind of gap as cal-structure S1. It is only the second guard: `calibration-dark-test` goes red for `chain-of` (65 failures) and for `unknown-in` (7).
- **Fix:** add `unknown-in|unknown-calibration|chain-of` to the `multi_engine.clj` pattern, and name them in AGENTS.md's list. `unknown-calibration` also matches `unknown-calibration-message`, which is only words; one extra warning there is cheap.
- **Older, same kind:** `effects.clj`'s `[]` for an unknown effect is in neither list. Changing it to `frame` gives no warning.

### 2. nit · `ShowSafetyThrows` still says a bad frame throws under an unknown effect · *Ran*
`.agents/skills/verify-safety-stage/SafetyStage.tla`, `ShowThroughSafety` and `ShowSafetyThrows`, and their rows in `SKILL.md`.

- **What's wrong:** the fix sends `showBad` through `ShowThroughSafety` when the chain fails, because `fill` and `apply-safety` then get `[]`. An unknown effect gives them `[]` too, but the model still makes that frame throw and report `[:safety id]`. Only a throw in `report-skips!` can do that in the code.
- **Why it matters:** little. Both ways are dark with an error. With `ShowThroughSafety` also open to `showBad` under an unknown effect, all ten invariants hold (1,233,056 states, one edit).
- **Fix:** let `ShowThroughSafety` take `showBad` when `FailsOn \/ UnknownOn`, leave `ShowSafetyThrows` as it is (for `report-skips!`), and say so in the two rows. Or leave it for the next model change.

## The light: old against new (*Ran*)

The probe loads `43071bbe`'s `multi_engine.clj` beside today's and compares `projector-frame` then `sanitize-frame`, bit for bit, over 34,000 cases:
- **Items:** nil, `[]`, `()`, `{}`, `#{}`, `""`, booleans, numbers, `##NaN`, a keyword, a symbol, an object, a string, maps, a set, arrays, an eduction, lazy seqs that are fine, empty, throw first, throw late or throw an InterruptedException, bad groups, unknown and disabled effects.
- **What an effect returns:** `[]`, nil, `()`, `{}`, `""`, an empty Frame, a vector of points, a number, a string, a map, false, a keyword, lazy seqs that throw late, a Frame with NaN and Inf or a short array. Each alone and before three other effects.
- **Around them:** five composed frames (lit, `[]`, nil, a vector, one with NaN); show, test pattern, E-STOP over each, idle, Identify lit and dark, nothing composed, a bad brightness; four zones, one unreadable; with and without a buffered request; with and without old errors.

| Question | Answer |
|---|---|
| Light the old code didn't send | none |
| A lit show now dark | none |
| Bits that differ | none. In 1,080 cases, all dark in both, the old code threw out of `projector-frame` to the provider and the new one gives `[]` |
| Lit with an error status | none |
| The status's state differs | none |
| Which error | a safety error becomes the calibration's, only for items that aren't a list and for a result that is no Frame |

- **The 1,080:** a result that can't be counted (a number, a keyword, a lazy seq that throws late). `show-frame` counts the calibrated frame outside `guard-safety`, so the old code threw there. The new `frame/n` stops that inside `run-chain`. It's a small gain the as-built doesn't mention.
- **An effect that gives no point on purpose** (`[]`, nil, an empty Frame) isn't a failure: a show is dark with no error, the pattern keeps its outline (144 lit points), as before.
- **Items that `seq` reads as empty** (nil, `[]`, `()`, `{}`, `#{}`, `""`, an empty lazy seq or array) draw uncalibrated with no error, as before. A map or a string with something in it is an unknown effect: dark, with its error.
- **E-STOP and idle:** same bits and same cleared errors. E-STOP over a playing show isn't `projector-frame`'s: the dark latch stops it before, and the delta doesn't touch the latch.
- **The load meter:** on the cases whose error moved, the frame's record now says 0 points and dark. It said the uncalibrated count, or was lost with the throw.
- **`[:calibration id]`** ("X skipped") can now stay beside the new error where the old code cleared it first. The status reads it only when nothing is an error, and the next chain that works settles it.

## Interrupts and Stop
- **On a frame** (*Ran* for the exception, *Read* for the rest): `run-chain` already caught Throwable, with `guard-safety` and the provider doing so around it, so no interrupt got further before. The interrupt flag after the call is the same in both. Nothing on this path blocks, and Stop works by the engine's `:running?`, not by an exception from a frame.
- **`calibration-error`** (*Read*): InterruptedException is an Exception, so it was caught before too. Only Errors are new. The status poll's own catch already took them, and one laser's Error then cost every laser its status. The Error's class and message are now that laser's status, so it isn't hidden.
- **Idle:** `config-errors` gives the same answer, old and new, for every items case in the probe.

## The model (*Ran*, TLC 1.7.4 on copies outside the repo)

| Copy | Result |
|---|---|
| As committed | all ten hold, 1,217,792 states |
| `undrawn` not clearing `[:projector-effects id]` | `ErrorOnlyWithCause` breaks in 9 steps, as claimed |
| A sanitizer that keeps what the hold leaves (P1 taken out of the run) | `PatternWithinCeiling` breaks in 4 steps, as claimed |
| No hold | `PatternWithinCeiling` breaks in 4 steps |

- **`Cause`** (*Read*): `Drawn` is exactly the four draws on which `guard-safety` runs. `ComposedNothing` keeps the last drawn snapshot in `from`, as the code keeps its errors.
- **`HeldToCeiling`** (*Read*): right, and on the safe side. The code still lowers the finite channels of a point that isn't finite; the model keeps the whole point hot until the sanitizer drops it.
- The `file:line` references in the step table are right at `7a7fce0a`.
- I ran one edit, not two.

## `check-trailers` (*Ran*, in a clone at `e3d0cacf`)
- **Warns, as it should:** the hold taken out; the failed-chain or unknown test taken out of the pattern; a failed chain sent as `frame`; `frame/n` taken out; the show skipping calibration; the hold's comparison or its finite check changed.
- **Unrelated edits:** I edited the last line of every top-level form in both files, and added a form after each. Two warn without need: `(declare show-frame)`, whose hunk header names `test-pattern-frame`, and the last line of `test-pattern-mode`, which is `:calibrate`. A form added right after a guarded one warns too. All are harmless.
- `check_trailers_test.sh` passes, and none of the delta's commits lacks a trailer by the new patterns.

## The tests (*Ran*, `calibration-dark-test` alone, in the clone)
- **Clean:** 12 tests, 191 assertions, green.
- **`frame/n` taken out of `run-chain`:** 12 failures.
- **`calibration-error` back to Exception:** 1 error, in the new status test.
- **The ceiling walk's count** (*Read*): more than 8 a seed is 24 for the default three (it was 20) and 8 for one seed (it was 20). cal-structure counted at least 16 a seed over seeds 1 to 40. It limits the generator's reach, not the light, and its trailer says so.

## Not run
The full suites, UI, timing, seed sweeps, the scorecard. The probe is `~/.cache/w3-cal-fixes/probe.clj`, its results `summary.txt` beside it.
