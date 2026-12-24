# Wave 4, calibration lane (D23): review of structure and tests

Read at `c6c79b4e`, diff `66bbba55..c6c79b4e`. Lens: structure, tests, the ceiling walk, cost, docs, `check-trailers`. Probes ran in a clone in `~/.cache/w4-cal-structure`, on macOS arm64.

**Verdict: LAND AFTER FIXES.** No blocker. I found no wrong light and no loosened assertion. Four should-fix, all in tests, scripts and docs, and seven nits.

## Should-fix

### S1. The ceiling test fails on good code for seed 37
`test/laser_show/backend/test_pattern_ceiling_test.clj:194`. *Ran.*

- **What's wrong:** the new check wants more than 8 failing chains a seed. `CEILING_FUZZ_SEED=37` on this commit gives 7: `(not (< 8 7))`, one failure.
- **Reach:** I counted the generator over seeds 1 to 200. Only seed 37 misses. The three older counters are safe (table below).
- **Why it matters:** this is wave 3's S2 again. Each failure message tells the reader to run one seed, and with this one good code looks red. The default seeds (37 against 24) and a 200-seed sweep pass.
- **Fix:** give the failing chains a smaller number of their own, for example more than 3 a seed (the minimum is 7). It limits the generator's reach only, so it loosens nothing about light. Say so in the trailer.

### S2. A bad group that isn't last in the list has no test
`test/laser_show/backend/calibration_dark_test.clj:417-420`, for `chain-of-maps?` at `backend/multi_engine.clj:70-80`. *Ran.*

- **What's wrong:** every wrong shape in the test has its bad item last or alone. I changed `(reduced false)` to `false`, so that only the last item counts. All six test namespaces stayed green.
- **Why it matters:** with that change, `{:items [{:type :group :enabled? true :itmes [mirror]} mirror]}` lights, with the status `:streaming`. As written it is dark, with the error. The fold ignores its accumulator, so this is an easy slip to make.
- **Fix:** add that case to the `doseq`. An item that isn't a map, placed first, is dark either way, so it wouldn't catch this.

### S3. `check-trailers` and AGENTS.md miss the renamed code and the tests that moved
`scripts/check-trailers:66,69`, `AGENTS.md:147`. *Ran:* one commit without a trailer for each change.

| Change | Warned? |
|---|---|
| `chain-of` no longer throws; `chain-of-maps?` weakened (two ways); `run-chain` ignores `:clean?`; `report-chain-failed!` | yes |
| `calibration-of` gives nil for a record that isn't a map, so the laser lights uncalibrated | **no** |
| `calibration-error`, `config-errors`, `undrawn`, `status-errors`: the error is lost | **no** |
| `effects.clj`: `:clean?` always true, so a failing effect is skipped again | **no** |
| `multi-engine-test`: `(is (= [] out))` weakened, in two of the dark tests | **no** |
| `calibration-dark-test`: the same | yes |

- **Why it matters:** `calibration-of` is what `chain-of` was, and the name was guarded for that reason. `:clean?` now decides whether a laser is dark. The tests still catch the `calibration-of` change, so this is the second guard.
- **Fix:** in the `multi_engine.clj` pattern add `calibration-of|calibration-error|config-errors|undrawn`. Add a line for `effects.clj` with `clean\?|facts|built-step`. Add `calibration` to the `multi_engine_test.clj` pattern. In AGENTS.md § Safety Stage name `calibration-of`, `chain-of-maps?`, `report-chain-failed!`, `calibration-error` and `chain-run`'s `:clean?`.

### S4. Two docs still describe the old behaviour
*Read.*

- `docs/OUTPUT_DRIVERS.md:222` still says a driver's warning comes "after any warning of the app's own: `"Corner Pin skipped; Interlock open"`". The app has no such warning now. The as-built note asks another lane for it, but `w4-hosts` and `wave4` both still have the line. The integrator has to change it, with the note's wording.
- `AGENTS.md:185` says "FS1 to FS7 are fixed" and lists what goes dark without a failing effect or a wrong shape. It should say FS9 and name both.

## Nits

- **N1. A condition that only two goldens need.** `multi_engine.clj:123`, `(when (or (empty? unknown) (seq errors)) …)`. *Ran:* with the condition gone, only `test-pattern-pin-test` goes red. With reports on, the unknown effect has just been reported, so `errors` isn't empty. With reports off, `report!` does nothing. So it never matters in the app, but it can hide a laser's error if that order changes. Removing it changes a safety golden's list of reports, which needs the owner's yes: a plan item.
- **N2.** `report-chain-failed!` (`multi_engine.clj:117-130`) both picks the message and reports it. A pure `chain-failed-message` beside `unknown-calibration-message` would split them. *Read.*
- **N3.** `u/maps-or-nil?` (`common/util.clj:134`) is the same check for cues, with two differences: nil passes, and it doesn't look inside groups. The contract wants both differences here. `persistent/check-chain!` refuses to open a cell with a bad list, while a rig file with a bad calibration opens and goes dark. A plan item, if anything. *Read.*
- **N4.** `test/laser_show/views/tabs/projectors_test.clj:28-37` still uses "Corner Pin skipped", with "a skipped calibration effect is named". Nothing in the app sends that now. Use a driver's warning. *Read.*
- **N5.** `verify-safety-stage/SKILL.md`: the Covers cells of `EditChain`, `ShowThroughSafety` and `PatternThroughSafety` don't list P2d and P2e. *Read.*
- **N6.** Two failing Corner Pins are named once (*Ran*: right today), but no test holds the `distinct`: without it everything stays green.
- **N7.** The contract doesn't say that a frame can make a working effect fail. *Ran:* Hue Shift throws `NumberFormatException` on an infinite colour (an add-on's, in the walk), so the laser is dark for that frame. Before, Hue Shift was skipped. It moves only towards dark: add it to the note's "Known" list.

## Safety assertions: only towards dark (*Read*)

| Test | Before | After |
|---|---|---|
| `a-failing-calibration-effect-darkens-the-laser` | positions kept, red raised | `[]` |
| `a-failing-calibration-effect-is-reported` | the rest drawn, a warning | `[]`, an error; drawn once the effect is gone |
| `a-failing-calibration-in-a-limit-is-dark` | some points, inside the limit | `[]`, which is stricter |
| `a-pattern-under-the-ceiling…`, `a-calibrated-pattern…`, `a-show-is-sent…` | a failing chain's other effects drawn | `[]` for a failing chain |
| `a-throw-while-reporting-goes-dark` | dark | dark, thrown from another place |

- The other edits pass the whole record instead of its `:items`, or drop checks of `[:calibration id]`, which nothing writes now.
- The ceiling, the tolerances, the default seeds and `tried-per-seed` are unchanged. Trials went up, from 60 to 100.
- The ceiling test takes "failed" from the same `:clean?` the code does, so it can't catch a wrong `:clean?`. `calibration-dark-test` can: it expects a literal `[]`.

## Does each new test fail for the change it guards? (*Ran*)

Each change was made in one JVM, over six namespaces: calibration-dark, multi-engine, the ceiling, output-runtime, not-a-frame-dark and the pattern's pin. All six are green without a change, and again at the end.

| Source change | Red |
|---|---|
| A failing effect is skipped again | calibration-dark (8 tests), multi-engine (5), the ceiling (3), the pin |
| A wrong shape doesn't throw | wrong-shape, config-errors, reports-off and others |
| A group's `:items` not checked; sets pass; items that aren't maps pass; `false` read as none | wrong-shape |
| A group that is off is checked too | disabled-is-no-failure |
| nil fails | no-calibration-draws, and most of multi-engine |
| The outline stays lit on a failure | effect-that-fails, wrong-shape, throws-once, the ceiling, the pin |
| No report; no name in it; never cleared | calibration-dark, multi-engine |
| `undrawn` keeps the error | cause-gone, fails-on-some-frames |
| The status gets only the `:items` | wrong-shape, config-errors and others |
| `calibration-of` drops a bad record | wrong-shape, reports-off, leaves-the-others-alone |
| The result's length isn't read | chain-that-throws |
| **Only the last item's shape counts** | **none: S2** |
| The unknown report without its condition | the pin only: N1 |
| No `distinct` | none: N6 |

## The ceiling walk's reach (*Ran*)

The pattern's chains, except the last row, which is a show's. The per-seed minimum is over seeds 1 to 200, 100 trials each.

| Chains | Default seeds, of 300 | Fewest in one seed | Needed in one seed |
|---|---|---|---|
| lift past the ceiling | 90 | 19 | 9 |
| stay under it | 173 (77 of them empty) | 39 | 9 |
| fail | 37 | **7** | 9 |
| a show above it | 254 | 68 | 9 |

It still reaches lifting chains: 90, where wave 3 counted 70. At 60 trials the fewest lifting chains in one seed would be 10.

## Cost

- **Scorecard** (*Read*, from the note; I didn't run it): +56 bytes a frame without a calibration, +376 with a Corner Pin. All four are inside the 15 % band, and no baseline moved. `projector-frame` is 5 % over its baseline, 4.5 % of it from before this diff.
- **Where the bytes go** (*Ran*, escape analysis off): the shape check is 0 bytes for no calibration, 16 for a list of 1 or 8 effects, and 128 for groups three deep. `chain-run` costs 304 more than `apply-effect-chain`. The other 56 are the key `calibrate` now builds for `ok!` on every frame.
- **Time:** *unverified*. AGENTS.md asks for a timing probe before a safety change lands: the integrator's.

## Structure, docs, model

- `multi_engine.clj` is 339 lines, and the change removes `report-skips!` and `report-chain!`. No new `or` default, dependency or pass-through. The unknown-effect check in `test-pattern-frame` is gone, so one path decides dark for both the show and the pattern.
- `FORMAL_VERIFICATION.md` and the step table match the code, and its `multi_engine.clj` line numbers are right. README needs no change (*Read*).
- `clj -M:tlc .agents/skills/verify-safety-stage`: twelve rows as recorded, exit 0, 1,473,880 states (*Ran*).
- kondo is clean on the six changed files under `src` and `test` (*Ran*).
- Every commit that touches the stage, its tests or its model has a `Safety-reviewed` trailer naming D23. `check-trailers` finds nothing missing (*Ran*).

## Not run

The full and UI suites, the 200-seed sweep, the scorecard, timing, the reflection check, and `replay.clj`.
