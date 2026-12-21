# Test-port lane: as built

Branch `packed-frame/test-port`, from `packed-frame/integration` at `f572321f` (P4 and P5 merged). Its full unit run had 39 failures and 100 errors over about 70 test vars. Every one was a test reading a Frame as a collection of points: `seq`, `first`, `nth`, `subvec`, `mapv vec`, destructuring, or `vector?`. Each stack trace's first app frame was in a test or in `test_support/points.clj`. None was in `src/`.

## Commits

| Commit | What |
|---|---|
| `cfe445e4` | `registry-property-test`: a preset's frame is read through `frame/->vectors`, and it must now be a Frame or `[]` (a new check). `scanner-tuning-test`: the preset and ILDA frames it tunes are read as vectors |
| `72595721` | `test_support/points.clj` (`max-diff`, `scaled`, `snapshot-brightness`) and `starter-test` read through `frame/->vectors` |
| `1e7bd1f7` | `show-clock-test`, `show-clock-replay-test`, `frame-service-test`: "has points" is `(pos? (frame/n f))`, and point reads go through `frame/->vectors` |
| `102323d4` | `chain-cache-test`, `chain-cache-walk-test`, `offline-render-test`, `reproduction-test`. The walk's digest also records `frame/frame?`, so memo on and memo off must agree on the kind of frame as well as its bits. `reproduction-test`'s `vector?` check became `frame/frame?` |
| `654526b8` | `multi-engine-test`: `lit-points` and the fit-region checks read through `frame/->vectors`, and "has points" is `frame/n` |
| `0e0ed9a0` | `zone-routing-integration-test`, `persistent-test` |
| `46de1266` | scorecard: the tick's `:radius` is read through `->vectors`, and six baselines that P4's Frames beat are lowered |
| `6ac79182` | scorecard: the chain, encode, projector-frame and pictures metrics take a Frame, as the producers now hand on |

No assertion was loosened. No safety test or safety-stage file changed. No `src/` file changed.

## Scorecard (macOS arm64, JDK 25.0.5, escape analysis off)

On the P4+P5 tree with vector metric inputs, these baselines were lowered (the producers build Frames):

| Metric | Old baseline | New baseline |
|---|---|---|
| tick | 1,191,511 | 445,950 |
| tick-recording | 291,921 | 190,080 |
| tick-show | 399,171 | 177,425 |
| ilda-decode | 231,730 | 98,506 |
| text-scroll | 27,000 | 15,314 |
| tick-stress-10 | 770,346 | 303,923 |

Then `circle-frame` became a Frame, with vector input before and Frame input after:

| Metric | Vector input | Frame input |
|---|---|---|
| chain-1fx | 114,202 | 42,634 |
| chain-4fx | 187,298 | 45,802 |
| chain-spread | 285,274 | 143,922 |
| chain-knob | 111,170 | 44,626 |
| projector-frame-pin | 147,642 | 52,354 |
| projector-frame-limit | 99,458 | 74,794 |
| encode | 5,914 | 226 |

Encode's frame now starts dark, as every preset's frame does, and the test checks that the sanitizer hands it back. Starting lit, a Frame costs 40,410: the sanitizer copies the array to put a dark point first.

Three baselines were raised, each with its reason in the commit and in `scorecard.edn`:

| Metric | Old baseline | New baseline | Why |
|---|---|---|---|
| reveal | 200,682 | 445,906 | a frame-op that still runs behind `effects/on-vectors` |
| clip | 90,522 | 335,498 | the same |
| projector-frame-blocked | 38,994 | 137,170 | the zone's clip and its dark-jump hold each build an array |

These stayed within 15 %, so their baselines were kept:

| Metric | Baseline | Counted |
|---|---|---|
| projector-frame | 8,186 | 8,714 |
| calibration | 3,914 | 4,002 |
| chain-3fx-identity | 2,394 | 2,482 |
| tick-pictures-200 | 932,554 | 1,023,754 |

## Checks

- Full unit suite (`clj -M:mac-arm:test`), once, at `6ac79182`: 4,055 tests, 870,977 assertions, 0 failures, 0 errors.
- kondo on src test scripts, `--fail-level warning`: 0 errors and 0 warnings.
- `clj -M:mac-arm:reflection`: passed.
- `clojure -X:callgraph callgraph-test/run`: green.

## Left open

- `animation/scanner_tuning.clj` reads vectors only: `seq`, `nth` and `vec` on its frame, so a Frame throws. Nothing in `src/` calls it, so its test reads preset and ILDA frames through `->vectors`. Whether it gets a Frame path is for the integrator or the owner, whenever it's wired in.
- Reveal and clip (along with smart scale, decimate's former wrapper, lens, scanner-geometry and grid-warp) still run behind `on-vectors`. Porting reveal and clip to the array would lower their scorecard rises.
- The safety stage's blocked-zone path builds two arrays (clip, then hold), and its builder grows past n when the clip adds points. Merging them would need the owner's yes and the safety gate.
