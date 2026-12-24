# Review · wave 3 · calibration lane · lens: light

**Commit:** `43071bbe` against `c9fbfdb4`. **Verdict: LAND.** I found no input where the change sends more light, light somewhere new, or a longer dwell. Two nits, neither blocks.

## How it was checked

- **Read:** the diff, `multi_engine.clj`, `test_pattern.clj`, `safety.clj`, `frame_rules.clj`, `frame.clj`, `frames.clj`, `point_budget.clj`, `effects.clj`, `kernel_run.clj`, the calibration effects, `fit_guard.clj`, both point encoders, `send-provided!`.
- **Ran (probe, outside the repo):** `~/.cache/w3-cal-light/probe.clj`. It loads the old `multi_engine.clj` from `c9fbfdb4` beside the new one, and compares the two after the sanitizer.
- **Ran:** `laser-show.backend.test-pattern-ceiling-test`: 6 tests, 46 assertions, green on the default seeds.
- **Not run:** TLC, the 200-seed sweep, timing, the UI suites, any hardware.

## Results

### Old against new, the test pattern (Ran)

1,500 random cases, each in Calibrate and in Identify: 1,170,923 points a mode. An add-on effect wrote hostile colours (±Inf, NaN, 1e308, 1e9, the doubles either side of 0.5 and of 1e-6, -0.0, negatives) and also moved, dropped, doubled and unplaced points, with and without Scale and a lifting curve. Four zones (two with blocked areas), brightness 0.05 to 0.5, with and without a buffered driver's budget, with and without a point limit that cuts the frame.

| Check | Differences |
|---|---|
| Points in the frame (so dwell, budget repeats, cut) | 0 |
| x or y, by bits | 0 |
| A point's dark or lit reading | 0 |
| A channel's wire code higher than before (IDN 8 and 16 bit; the point encoder's `:u8`, `:u12`, `:u16`) | 0 |
| A channel above 0.5 after the change | 0 |
| Points with a lower code than before | 291,689 a mode |

Why, by reading: the hold only turns a finite channel above 0.5 into 0.5, and the dark threshold is 1e-6, so no point can cross it. The fill, the zone, the sanitizer and the cut look at colours only through that threshold and `finite-at?`, so they take the same branches. Nothing after the hold raises a colour.

### A show (Ran)

The same 1,500 cases as a playing show: every frame bit for bit the old one, and the composed input frame unwritten. `hold-to-ceiling` has one caller, `test-pattern-frame`, and writes only its own copy.

### The `##Inf` decision: the claim is right (Ran)

Lit points on the wire when an effect gives every lit grid point a red of `##Inf`:

| Zone | No hold | As built | Lowering `##Inf` too |
|---|---|---|---|
| none | 144 | 144 | 523 |
| a limit | 143 | 143 | 381 |
| the centre blocked | 216 | 216 | 538 |
| a limit, two blocked | 262 | 262 | 576 |

Lowering `##Inf` would light 238 to 379 points that are dropped today. What stays lit is the outline. `##-Inf` and `##NaN` are dropped either way; 1e308 is finite and is held to 0.5.

### The outline (Read, and in the comparison above)

It joins after the hold with the brightness `engine-inputs` clamped, so it's at most 0.5 and has the same bits as before.

### D12: a chain that throws (Ran)

Both failing chains, four zone and budget combinations, in all three modes: 0 points sent. Before, a readable failing chain sent the uncalibrated picture (59 to 2,346 lit points of a show, 523 to 2,092 of the pattern). An items value that isn't a list, and a last effect that returns no Frame, were dark before and still are, through `guard-safety`. `[]` takes the path an unknown effect and a failed zone already take.

## Findings

**1. Nit · Ran · `src/laser_show/animation/test_pattern.clj:26-29`, `README.md:125`: exactly 0.5 goes out a hair above half on drivers that round.** Not a regression: the same code went out before for the slider at its top, and anything held was higher.

| Encoder | Code for 0.5 | Of full scale |
|---|---|---|
| IDN 8 bit (truncates) | 127 | 49.80 % |
| IDN 16 bit (truncates) | 32767 | 49.999 % |
| Point encoder `:u8` (rounds) | 128 | 50.20 % |
| `:u12` | 2048 | 50.01 % |
| `:u16` (LSPS) | 32768 | 50.0008 % |

So the README's "never above half power" is off by at most half a code on LSPS and add-on drivers. Fix: none needed. Lowering the constant to hide the rounding would change a limit's value, which is the owner's call, and I don't recommend it.

**2. Nit · Ran · `as-built-w3-calibration.md`, the D12 table, row 2: "Before" is right only for a chain that can be read.** For one that can't (`[{:type :group :items 5}]`), the test pattern was already dark: `unknown-calibration` threw on it inside `guard-safety`, which also reported `[:safety id]`. The change there is only the wording of the error. Fix: say "a readable chain" in that row.

## Looked at, nothing to fix

- **Hue.** Each channel is held on its own, so a lifted pattern looks closer to white than its curve makes it. No channel rises, so no wavelength gets more power. The as-built note says so.
- **A chain that throws on some frames** now alternates picture and dark, where it alternated calibrated and uncalibrated. Less light, and each lit frame still starts dark. The as-built note lists it.
- **Calibration that squeezes the pattern into a small spot** still concentrates it, as before and as the as-built note says. The ceiling bounds a channel's value, not the energy on a spot.

**LAND**
