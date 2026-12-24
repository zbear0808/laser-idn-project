# Wave 5 review: the safety part, light and correctness

Read at `6f612fd9` (2026-12-24): `c583331d` (a factory takes `[params ctx]`) and `bd27721a` (one modulation context), against `d2946e5c`, the lane's base. The views lane isn't in.

**Verdict: LAND AFTER FIXES.** No finding in the code. The one fix is the paperwork of a safety-stage change (S1).

## Findings

| # | Where | What | Severity | |
|---|---|---|---|---|
| S1 | `c583331d`; `.agents/skills/verify-safety-stage/SKILL.md` (its Sync line, `9f410456`) | `check-trailers` warns twice: `c583331d` has no `Safety-reviewed:` trailer, and the safety model's sync commit is behind `animation/effects.clj`. **Fix:** put the trailer on the merge once the reviews are in, and move the Sync line. The change touches no step of the model: the factory call is still inside the same try, and `failed-to-build`, `unknown-effect`, `note-failed!` and `:clean?` are untouched. The lane reports TLC at exit 0 on this code; I didn't run it. | should-fix | Ran (`check-trailers`), Read |
| S2 | `animation/effects.clj:640` with `animation/modulation.clj:28` | The one behaviour change found. `make-base-context` turned `:accumulated-ms` into a double at once; `make-context` passes it on. With a nil there, a spatial keyframe animation that scrolls or moves in beats threw (dark as a calibration) and now draws, as a plain wave in beats always did. **Not reachable:** every writer gives a number (`cue_timing.clj`, `playback.clj:61` and `:146`, `replay.clj:289`, `show_time.clj:245`). No fix needed; "no behaviour change" is true of every context the app makes. | nit | Ran |
| S3 | `animation/effects.clj:670` (`with-params`), `.clj-kondo/hooks/laser_show/animation/effects.clj:4` | A call of the old shape, `(with-params [time-ms bpm params ctx] …)`, still compiles and lints: the macro takes the first two, so `params` is the time. None is left in the repo. A number param then reads nil and throws at the first point that reads it, so it fails dark. **Optional fix:** assert two arguments in the macro, as `kernel` asserts its options. | nit | Read |

## Same bits, same throws

*Ran.* One probe file (`/tmp/w5light/probe.clj`), run once on `d2946e5c`'s `src` and once on HEAD's: 92,429 cases each, every output compared by `doubleToLongBits`, with `:clean?`, `:deferred?`, the failed effects and the reported errors.

- **All 24 registered effects**, as a cue's chain (`chain-run`) and as a calibration (`apply-projector-effects`).
- **Params:** in range, past the range, nil, NaN, ±Inf, text, keywords, maps, an unknown modulator; `:params` itself nil, a number, text or a vector.
- **Modulators:** every registered type, on and off; waves with Spread, Across, Restart on, `:once`, seconds, a knob or a wave in a setting, and bad settings.
- **Keyframes:** time and spatial drivers, repeats, scroll, moves, restarts, bad ones. Clip envelopes and `:param` curves too.
- **Contexts:** a cue, a clip, whole numbers, nil, `{}`, missing times, NaN and text beats, and a nil `:accumulated-ms`. Factories were also called directly with a nil ctx and with one that has no `:mod-ctx`.
- **Chains:** 4,000 seeded ones with nested groups, effects off, unknown ids and `:clamp-after? false`; `resolve-effect-params`; and each effect on the effects grid through `generate-frames-by-zone`, the cue at 131 BPM and the grid at 60.

**Result:** 210 cases differ, all S2's nil `:accumulated-ms`. The other raw differences were the JVM leaving out or shortening the text of a repeated NullPointerException or ClassCastException; the class, the effect named and the output were the same.

**Time and tempo.** No effect read the two arguments itself: the old factories only passed them to the resolvers, which used them only when the context lacked its own. No modulator or keyframe reads `:time-ms` or `:bpm`. Trace Fade reads `:effective-beats` or `:accumulated-ms` from `:timing-ctx`, before and after. *Ran* on HEAD (`probe2.clj`): with only `:time-ms` (99,999) and `:bpm` (7) changed in the cue's context, 17,929 cases gave the same bits and errors as before the change, none different. So dropping the cue's `:bpm` from the grid's context (`frame_service.clj`) changes nothing. Presets still get `:time-ms` from the timing context, which this doesn't touch.

**The shared context.** The old per-point context added only the point count. The compilers take that as an argument and none reads it from the context, so frames of different sizes can share one.

## A factory of the old arity

*Ran* (`/tmp/w5light/arity.clj`): factories of 4, 3, 1 and 0 arguments, and an old variadic one, as `:point-kernel` and as `:frame-op`.

- **In a calibration**, alone or in a group, in a show or under the test pattern: 0 lit points, the outline dark too, and the card says "Its calibration failed at Add-on arity-4, so it stays dark". `[:effect id]` has the ArityException.
- **Switched off:** draws, no error, as before.
- **In a cue:** skipped and reported, the frame unchanged, as for any effect that throws.
- A variadic `[t b & [params ctx]]` gets no arity error: it reads nil params and ctx. Mine threw because it checked; one that ignored them would draw. No such factory exists here, and add-ons have no API to register an effect.

**None is left** (*Read*, by grep): `src`, `test`, `dev`, `scripts`, `docs`, the add-on fixtures and the skills. `verify-safety-stage/replay.clj:144` was fixed in `6f612fd9`. `chain_cache_test.clj:203` takes `[& _]`, which is fine. The kondo hook needs no change.

## The three safety test files

*Read.* Each changed line differs only in the stub's argument list; no assertion, tolerance or seed moves. *Ran:* `calibration-dark-test` at HEAD, 21 tests, 3,974 assertions, green.

## Not checked

TLC, the allocation scorecard, any timing, and the other two safety namespaces. The lane quotes the scorecard and ran TLC; the timing probe AGENTS.md asks for before a safety-stage change lands is still to do, on a quiet machine.
