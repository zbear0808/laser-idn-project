# Review · wave 4 · calibration (D23), the fix round

**Diff:** `6e8270d6..f4aacb80` (`src/` at `6e8270d6` is `c6c79b4e`'s, file for file). Lens: light `c6c79b4e` didn't send, a fine laser darkened, an error hidden.

**Verdict: LAND.** Three nits, none about light.

- **New light:** only what the round means to restore: a healthy laser that one bad point used to darken. All of it stayed inside the zone in the probe. No point that isn't finite lights, at once or later in a chain.
- **Fine laser darkened:** none found.
- **Error hidden:** one log line (nit 2). No card or status error is lost.

## Findings

### 1. nit · Ran · `scripts/check-trailers:67` and AGENTS.md § Safety Stage: the code that marks an effect failed or unknown isn't covered

`chain-run`'s `:clean?` comes from what `make-effect-stage` (`animation/effects.clj:399-422`) and `unknown-step` give. The pattern has only `clean[?]|facts|built-step|note-failed`, so these edits get no warning (sandbox repo, real file):

| Edit | Effect | Warns |
|---|---|---|
| `make-effect-stage` treats an unknown effect as off | a calibration with an unknown effect lights: 2 points, 0 today (*Ran*) | no |
| its catch gives nil, not `failed-to-build` | a calibration effect that can't be made counts as clean (*Read*) | no |
| `unknown-step` never says unknown | an unknown effect is no longer caught there (*Read*) | no |

- **Why only a nit:** the check is advisory, the old script missed these too, and `calibration-dark-test` covers both unknown and unmakeable effects.
- **Fix:** add `make-effect-stage|stage-of|failed-to-build|unknown-(effect([^-]|$)|step|in[?])` to that line. With it the three warn, and an edit to `on-points` still doesn't (*Ran*). Name `make-effect-stage` in AGENTS.md beside `chain-run`, and add one of these edits to `check_trailers_test.sh`.

### 2. nit · Ran · `animation/effects/color.clj:28-36`: a cue whose colour is saved as NaN now goes dark with nothing in the log

A circle with Red `##NaN` under Hue Shift draws nothing before and after. Before, the log had a WARN under `[:effect id]` (blaming Hue Shift); now there is none. No UI reads that key, and the same cue without Hue Shift was always silent. **Fix:** none needed here. The as-built's "An effect that gives NaN hasn't failed" could say it holds for cues too. Reporting a preset's NaN parameter, as an effect's is, would be the real fix, in another change.

### 3. nit · Ran · `as-built-w4-calibration.md`, "Goldens changed": two facts missing

- `[:chain :throw-in-the-middle]` changed because the **test's input** did (Hue Shift 20 became `##NaN`, `effects_bits_test.clj:164`), so 9 of its 18 cases are finite frames that changed. The sentence reads as if every changed case had a bad value.
- `effects_pin.edn` has no count. It is in the table below.

## The four goldens, case by case

Every case was dumped from both trees and compared point by point. Each tree reproduces its own goldens, so the files hold what the code draws.

| Golden | Cases | Changed | Threw before | Didn't throw before | Changed without a non-finite value |
|---|---|---|---|---|---|
| `effects_pin.edn` | 3,326 | 64, in 8 groups | 48 (Hue Shift, Saturation, Oklab: 16 each) | 16 (Set Hue) | **0** |
| `effects_bits_frames.edn` | 5,982 | 212; 203 with the test's input held the same | 187 of the 203 | 16 (Set Hue) | **0** of the 203 |
| `effects_bits.edn` | the 12 effect groups of the row above | the same cases | | | **0** |
| `frame_ops_golden.edn` | 4,500 | 302, all Grid Warp | 302 | 0 | **0** (each has a bad x or y) |

- **`effects_pin.edn`:** all 64 are on frame 1, the only one of its three with NaN. The circle and the finite odd frame didn't move in any group. In the 16 Set Hue cases only the bad points differ. The 48 went from "skipped, 1 failure" to "drawn, 0 failures". The three `:keyframes` groups and every preset are unchanged.
- **`effects_bits*`:** the changed frames are 1, 3 and 5 and the keyframes' edge frame, exactly the ones with a non-finite value.
- **`:throw-in-the-middle`:** with the input held the same, `##NaN` gives the same bits in both trees on all 6 frames, and 20 differs only on frames 1, 3 and 5. The new input still tests a throw in mid-chain.
- **Unchanged:** the calibration groups, `test_pattern_pin.edn`, `sent-frames/golden.edn`.

## What else was checked

| Claim | How | Result |
|---|---|---|
| Finite points keep their bits | *Ran*: 672 ordinary finite frames; four hue effects at every parameter, modulator and keyframe variant, three warps, Corner Pin | all the same bits |
| The same with huge finite values (to `Double/MAX_VALUE`) | *Ran*: 672 frames | the same wherever the old code didn't throw. It threw in 230 (warps, Oklab), and now none do |
| Good points beside bad ones are drawn right | *Ran*: 528 frames, new code against the **old** code on the same frame with each bad point made dark | every good point the same bits, every bad one still not finite, 0 failures |
| A bad colour never lights later | *Ran*: each hue effect, then each of 446 stages (every registered point effect, its variants and choices, RGB Curves that lift black, warps), 14 bad points, in a cue and in a calibration, through the laser frame, the zone and the sanitizer | 0 lit |
| The mesh and segment casts | *Read*: `floor` clamped as a double and then cast is the same cell for any value a long holds. A non-finite coordinate gives non-finite x and y | right |
| Set Hue with `:lit-only?` | *Read*: a lit point always has a value above 0, so the dropped `pos?` check was redundant for finite colours | the same |
| `chain-run`'s other callers | *Read*: the chain cache keeps only clean runs, whose `:failed` is `[]` and `:error` nil. `apply-effect-chain` passes no facts, so `note-failed!` does nothing | unchanged |
| A failed run is always dark | *Read*: every path out of `run-chain` that isn't clean gives a `ChainFailed`, also with no name and no throw to show, and both callers turn it into `[]` | right |
| Names | *Read*: from this run alone, so another laser's failure can't leak in. A blank or non-text name falls back to the effect's | right |
| The new messages | *Read*: only the words change; the key and when it is reported and cleared are as before | right |

**The light that is new against `c6c79b4e`:** a finite coordinate from about 1e18 made Lens, Scanner Geometry and Grid Warp throw, and the laser went dark. Now it draws, as it always did with no calibration. Over 200 frames a case, with a limit and a blocked area, no lit point fell outside the zone. By the light review, only an add-on's effect makes such a coordinate.

## The dark-export notice

*Ran*, old against new: 140 exports (five cues, 14 calibrations, both formats). **Every file is the same, byte for byte.** Nothing was reported to the live laser's status.

- **Working export:** no reason given, so a plain "Exported". The same for a failing effect that is off, a Blackout calibration, and a cue that is dark or all bad points by itself.
- **All dark from a failed calibration:** the card's reason each time (failing, unknown, wrong shape, NaN hue), also when the first dark frames were the cue's own.
- **Partly dark:** once a frame has lit, no reason is given, so it says plain "Exported", as `c6c79b4e` did (*Read*, and the lane's test). I found no built-in effect that fails on some lit frames and not others; an add-on's could.
- **Cancelled:** closing the file chooser changes nothing, and a running export can't be cancelled. If the write fails, the error notice wins and no dark reason is given (*Read*).
- **Asking twice:** `calibration-failure` runs the chain again only on dark frames before the first lit one. The bytes show that it changes nothing.

## Docs, trailers, tests

- AGENTS.md: every name it lists exists. `verify-safety-stage`'s line matches the code.
- `check_trailers_test.sh` passes. `check-trailers` on the round's 9 commits: nothing missing.
- `calibration-dark-test`: 21 tests, 3,974 assertions, green.
- **Not run:** the full and UI suites, TLC, the 200-seed sweep, timing, the scorecard.

**LAND**
