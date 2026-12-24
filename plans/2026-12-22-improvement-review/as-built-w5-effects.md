# Improvement review 2026-12-22 · Wave 5 · effects: as built

**Status:** Done, less M3 (2026-12-24)   **Branch:** `improvement-review/w5-effects`, from `d2946e5c`

| Item | Commit | What changed |
|---|---|---|
| 3.2, 03 Q4 | `810fd0fe` | `time/oscillate` returns a primitive double. So does `shifted` in `modulator_evaluators.clj`, whose `cond … :else` boxed a second number at each point |
| 3.7, 03 Q5 | `f1f0b8ce` | The modulator compilers' docstrings; the mis-indented require |
| 3.7, 03 Q5 | `2aff4a1a` | Blackout, Axis Transform, Text and Abstraction say `:boolean`, not `:bool` |
| 2.10, 03 M2 | `bd27721a` | One modulation context: `make-base-context`, `base-context` and their cache are gone, and so are `:time-ms` and `:bpm` in it. The resolvers and `with-params` take `params ctx`. Four `or`-default rows gone |
| 2.10, 03 M2 | `c583331d` | A factory is `(fn [params ctx])`. **Touches `make-effect-stage`: see below** |
| 3.2, 03 M4 | `6b2b7805` | `timeline/`'s `model`, `playback`, `recording`, `takes`, `shows` and `timecode` turn both compiler warnings on: 89 boxed-maths warnings fixed, no reflection |
| 3.2, 03 M4 | `8cb4dc01` | A show's end is a delay beside its replay index, worked out once per version of the show |

The kondo hook needed no change: it reads whatever `with-params` is given.

## The safety stage

`c583331d` edits `make-effect-stage`, which AGENTS.md lists as safety stage code and the brief's list doesn't. A smaller factory can't be had without it. The edit drops two arguments from its one call; the try, the catch, `failed-to-build`, `unknown-effect` and `chain-run`'s `:clean?` are as they were. The stub effects of `calibration_dark_test`, `test_pattern_ceiling_test` and `multi_engine_test` lose two unused arguments; no assertion, tolerance or seed changed.

- `clj -M:tlc .agents/skills/verify-safety-stage`, run on that code: exit 0, every result as recorded.
- **Still to do before it lands:** the reviews through different lenses, a timing probe on a quiet machine, and the `Safety-reviewed:` trailer, which the commit doesn't have because nobody has reviewed it. The model's sync commit isn't moved.
- To leave it out, revert `c583331d` alone: `bd27721a` stands without it, its factories ignoring the first two arguments.
- An add-on effect or stub still taking four arguments throws an arity error, so it is skipped with its error in a cue and darkens a laser in a calibration. No shipped add-on registers an effect.

## Dropped

- **2.10, 03 M3, one shape-param reader.** Built, tested and taken out. Holding a count to its spec changes recorded goldens: the stress rig (`test-support/rigs.clj`, `stress-items`) draws circles of 500 points and Circle's Point Count ends at 128, so 96 rows of `frame_packed_golden.edn` moved. Spiral rows recorded at 7 points, one under its minimum, moved there and in `effects_pin.edn`. Other fixtures ask for 999 to 2,999. The brief says goldens stay, and M3 is a behaviour change for numbers out of range. What it would fix is still there: a hand-edited NaN draws nothing, text costs its cue, and a Point Count of 10⁹ asks the clock's thread for tens of GB. To do it, put those fixtures on in-range counts and re-record first. No preset in the shipped shows or the test and example `.edn` files is out of range (417 checked).
- **03 Q5, one `mapv-same`.** The three differ on what isn't a vector: `util`'s gives back an unchanged list, `automation`'s makes it a vector, and `model`'s makes nil `[]` too. One would need an adapter at two of them, as long as the copies.
- **03 Q5, the comet's head once a frame.** It allocates nothing, so the scorecard can't show a gain, and a bad number would then throw in the factory instead of at a point.
- **03 Q5, `_h` in Set Hue.** Already gone.

## Red runs

- 3.2 Q4: `chain-spread` at 93,570 with the hint alone, 45,570 with both; the scorecard failed each time until its baseline was lowered.
- 3.2 M4: `a-shows-end-is-worked-out-once-per-show-version-test`, 31 reads in 30 ticks, now 2 at most.
- The rest are refactors under the existing goldens.

## Allocation scorecard (bytes a call, macOS arm64)

| Metric | Before | After Q4 | After M2 and M4 |
|---|---|---|---|
| chain-spread | 141,570 | 45,570 | 45,562 |
| tick-show-takes | 167,305 | 167,113 | 135,257 |
| tick-show-plain | 143,551 | 143,359 | 133,823 |
| tick-show-param-curves | 240,414 | 240,294 | 230,502 |
| tick-recording | 181,988 | 181,796 | 172,412 |
| tick-show | 194,956 | 194,908 | 190,380 |
| tick | 438,335 | 438,142 | 433,630 |

Two baselines lowered: `chain-spread` and `tick-show-takes`. The final run was green on all metrics. No timing was measured.

## Checks

- Unit, focused, all green on the final source: the effects, modulation, keyframes, presets, frame, show time, clock, replay, offline render, open sweep, routing and calibration namespaces, every `timeline` one (before `8cb4dc01`; its playback and walk tests again after), docs and comments.
- The bits, pin, packed-frame, frame-op, test-pattern and rig-show goldens are unchanged.
- kondo on `src test scripts`: 0 warnings. Reflection check: passed, baseline unchanged.
- Contact sheets in this worktree's `debug-output/` (gitignored): `w5-effects-before.png` and `w5-effects-after.png`, a spread wave, Trace Fade, Set Hue and scrolling keyframes over 7 beats. The same file, byte for byte.
- Not run, as lanes don't: the full suites, UI tests, sweeps, timing tests.

## Requests for other lanes

- **readers**, `.agents/skills/verify-safety-stage/replay.clj:19`: `(fn [_ _ _ _]` becomes `(fn [_ _]`. As it is, that stub fails for its arity, not for what it returns.
- **readers**, `events/handlers/timeline.clj:489`: `:bool` can leave `clip-param-types`.
- **views**, `views/components/parameter_controls.clj:3` and `:368`: `:bool` becomes `:boolean`, and `(:bool :boolean)` becomes `:boolean`.

## Timing (the integrator, 2026-12-24)

`projector-frame`, one call, shipped JVM flags, M-series Mac, 8 cores, no other busy JVM: median of 40 × 1,500 calls after 15,000 warm-up calls, two runs each, master at `b3c5d4954` against wave 5 merged with it. No case is measurably slower.

| Case | Before, µs | After, µs |
|---|---|---|
| Show, 1,000 points, no calibration | 2.4, 2.4 | 2.5, 2.5 |
| Show, Corner Pin | 13.3, 13.2 | 13.0, 13.2 |
| Show, groups two deep with a Corner Pin and a curve | 20.9, 21.2 | 21.1, 20.9 |
| Show, blocked area and Corner Pin | 66.2, 65.9 | 67.1, 69.5 |
| Pattern, Corner Pin | 16.9, 13.8 | 15.9, 16.0 |
| Pattern, a curve that lifts it | 17.0, 14.9 | 17.1, 17.1 |
