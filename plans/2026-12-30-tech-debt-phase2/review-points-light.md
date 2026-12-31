# Review: point counts (`04-points.md`), lens: light somewhere new

**Read:** `git diff tech-debt-phase2/plan...tech-debt-phase2/points`, in `tech-debt-phase2/integration` at `ee4da8581` (points is merged there; `effects.clj` is unchanged since).

**No blocker, no should-fix, one nit.** A calibration's later effects do get other values, but every bound on light is still after them.

## Findings

1. **nit**, `.agents/skills/verify-safety-stage/SKILL.md`, `Sync:` line. *Ran, Read.* `217638f11` is true for the points branch, but on the merged tree the runner lists four covered files changed since: `multi_engine.clj`, `output_errors.clj`, `output_runtime.clj` and `show_clock.clj`, from the other lanes. I read those hunks: they add `:cause`, `:kind` and `:driver` to errors and change which setting turns MIDI Clock on. No stage, key, order or failure path of the model moves. **Fix:** the integrator moves `Sync:` in a commit of its own, after the last lane is merged.

## Is each bound still after the calibration?

*Read.* The change is inside `effects/chain-run`; nothing outside it moved.

| Path | After the calibration |
|---|---|
| Live show | `show-frame`: `fill`, `apply-safety` (in `guard-safety`), then `sanitize-frame` with the driver's limit in `send-provided!` |
| Test pattern | `hold-to-ceiling`, then the outline joins, `fill`, `apply-safety`, `sanitize-frame` |
| Identify | The same `test-pattern-frame`; its dark flash and E-STOP run no chain |
| `.ild` export | `offline-render/sent-frame`: `projector-frame`, then `sanitize-frame` cut to `ilda/max-points` |
| Warm-up, buffer test | `projector-frame` through real engines, so sanitized; the sessions reach no device |
| Add-on export | Takes the preview, not a laser's calibrated frame; sanitized. As before |

## Can a remade stage get past a bound?

- **Brightness:** no. The remade stages all run before `hold-to-ceiling`. A NaN or Inf channel is left for the sanitizer, which drops the point.
- **Position:** no. The zone reads the final points. The chain's own deferred clamp is kept: each remake passes through `chain-stages` with the same `clamp-final?`, and an instance's `:clamp-after? false` is read again.
- **Count:** no. `fill`, the zone and the driver's cut all count the frame the chain gave. Decimate's budget doesn't read the count; Warp after Decimate could already add points.
- **Values:** tighter than before. Point Index is `idx / (n - 1)` of the count, so with a stale, smaller count it ran past the parameter's declared range; now it stays inside.
- **A failed remake:** dark. `remade-or-throw` throws, `:clean?` stays false, and `multi-engine/run-chain` drops the fallback's frame.

## Probe

*Ran* headless, `/tmp/tech-debt-phase2/points-light/probe.clj`. 900 random calibrations (seeds 11 to 13) of one to three pairs, each a count-changing effect then one that mostly reads the count, plus stubs that write NaN and colours up to 3.0, throw x out to ±2, or can't be made for an odd count. Each ran as a show, Calibrate and Identify, live (half with a buffered driver's request) and through `sent-frame`, in three zones.

| Check | Result |
|---|---|
| Lit moves outside a limit or inside a blocked area (41 samples a move) | none |
| Pattern or Identify channel above 0.5 | none |
| Channel that isn't finite | none |
| Light when an effect fails for a count it meets | none |
| Same bits as each effect alone, then the ceiling, outline, `fill`, zone and sanitizer (777 compared) | 769 equal; 8 dark where the oracle is lit |
| Every effect's factory at 0, 1, 2, 7 and 1,000 points, each float parameter on Point Index (495) | none fails |

- The 8 are the "can't be made for an odd count" stub failing at the first count: dark, as § 5's third row says.
- With **no** zone set, 136 of the 2,700 live frames had lit points past ±1. All come from my stub, which doesn't clamp; the default zone returns a frame as it is, before and after this change, and `scale-xy` clamps on encoding.

I didn't run the old code beside it, or any sweep, timing or scorecard.

## The skill's text

- **"Left out" entry:** true. An effect that can't be made for the count an earlier one leaves darkens the laser on the frames where that happens, with an error, and the chain runs afresh each frame.
- **`Covers`, `run-stages`:** true. It is where a failed remake now makes the run unclean.
- **`Sync: 217638f11`:** true at that commit. `5a5f564e3` is the only commit since `5b558566c` that touches a covered file, and it changes no step, order, key or promise in the model.
- **TLC**, *ran* on the merged tree: 1,473,880 states, every result as recorded.

VERDICT: land
