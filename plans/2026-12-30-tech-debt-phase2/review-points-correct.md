# Review: point counts, correctness and concurrency

**Read at:** `38caa42a4` (`tech-debt-phase2/points`); `src/laser_show/animation/` is the same in the integration branch at `ee4da8581`. **Lenses:** correctness; concurrency.

**VERDICT: land** (for these two lenses). No blocker, no should-fix, one nit.

## Finding

1. **Nit** (*Read*). `src/laser_show/animation/effects.clj`, `remade-or-throw` then `apply-pair`: an effect of a show that can never be made for the new count is reported twice a tick, once by each `make-effect-stage` call. Its `:count`, and the "still failing: N times" log line, read double. The as-built note says this for a NaN parameter only. The 10 s log limit holds, and the drawing and `:clean?` are right. Fix: add this case to the note; it isn't worth code.

## Correctness: what I checked

*Ran*: a headless probe, 6,000 random chains of 3 to 7 effects. About half the effects change the count, some are disabled, some have Point Index keyframes, about half of the XY ones defer their clamp, and the tail of each chain is in a group. Each ends with Intensity on Point Index. 4,274 changed the count at least once, 2,175 at least twice, up to six times.

| Compared, bit for bit | Differ |
|---|---|
| The chain and its effects run one chain each, clamps deferred in both (`:defer-final-xy!`) | 0 |
| The one-by-one fallback (forced by a last effect that throws) and the normal run | 0 |
| Points outside -1..1 after the chain's own final clamp | 0 chains |

No effect reported a failure. Every registered effect can also be made for 0 and for 1 point.

*Read*:
- **Dropped pairs:** `pairs-after` finds the op by its stage's identity, and `stage-of` makes a new map each time, so nil and unmade pairs can't shift it, nor can one instance listed twice.
- **Several changes:** each remake starts from the current pairs and the updated context, and the index restarts at 0 on the new stages.
- **Nothing left to run:** an op that is the last pair remakes nothing, and the final clamp still runs. A tail of only nil or unmade pairs ends the loop.
- **No hang:** `remade` turns `unknown-effect` into `failed-to-build`, so `run-end` never meets a stage with neither `:op` nor `:kernel`.
- **Fallback:** a pair is remade only when its frame's count differs from the first one, so if an earlier effect throws and leaves the frame alone, the original stage is used.
- **`:clean?`:** true only when nothing threw and every pair was made for the first count. A failed remake always throws in `run-stages`, so it can't be true then.

## Concurrency: what I checked

*Ran*: the same 6,000 chains on 8 threads at once, sharing effect instances, the setup cache and the registry: 0 results differ from the run on one thread.

*Read*:
- **Scratch:** Corner Pin's and Warp's scratch arrays are made in the factory or the op, on the calling thread. A remade stage is a local of `run-stages` or `apply-pair` and is never stored.
- **Factories now run between ops:** no effect keeps a frame or scratch in a `ThreadLocal`. The only one is the shared modulation context, keyed by the timing context, which a count change doesn't touch.
- **Setup cache:** it holds parameters, not resolvers or counts, so a hit for the new count is right. A clear by another thread in mid-chain only makes them be worked out again.
- **Shared tables:** the colour curve and mesh caches are only read by the kernels.
- **Registry:** an effect replaced in mid-chain fails the cache's `effect-def` identity check and is set up again; one removed is skipped in a show and darkens a calibration.

## Tests

The new assertions depend on the fix: the property compares with separate chains, and the new rows in `calibration_dark_test.clj` and `effects_static_test.clj` need a stage made for 7 points. I did not repeat the lane's red runs.

**Not checked:** timing, the 200-seed sweeps, the scorecard, the contact sheets and TLC (the lane's or the integrator's). The probe is `/tmp/tech-debt-phase2/points-correct/probe.clj`.
