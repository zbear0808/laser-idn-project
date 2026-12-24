# Wave 3, calibration lane: failure and fail-dark

Read at `43071bbe`, diff `c9fbfdb4..43071bbe`. Lens: every way a calibration chain can fail, and what the laser and its card do.

**Verdict: LAND AFTER FIXES.** The code is right: in every case I tried, a chain that throws as a whole is dark from the first frame. The one fix is a sentence in a doc (finding 1). The rest are nits and two questions for the owner that D12 doesn't cover.

## What I ran

- A probe (`~/.cache/w3-cal-fail/probe.clj`) of 29 chains through the old (`c9fbfdb4`) and new `projector-frame`, then `sanitize-frame`, each as a show and as the test pattern, with the default zone. It also reads the card's status (`projector-status` over `status-errors`) when drawn, idle afterwards, and fixed.
- `calibration-dark-test`: 10 tests, 117 assertions, green.
- `clj -M:tlc .agents/skills/verify-safety-stage`: ten rows as recorded, exit 0.

## What each failure does (Ran)

"Lit" is points on the wire, a show / the pattern. A healthy frame here is 2 / 523.

| The chain | Old lit | New lit | The card while drawn, new |
|---|---|---|---|
| A group that can't be read | 2 / 0 | 0 / 0 | "Its calibration failed, so it stays dark: …" |
| An effect gives a vector or a number, then a Scale with its clamp off | 2 / 523 | 0 / 0 | the same |
| An exception whose `getMessage` throws an Error | 2 / 523 | 0 / 0 | the same |
| Groups 20,000 deep (StackOverflowError) | 2 / 0 | 0 / 0 | `status-errors` throws (finding 5) |
| An effect gives a vector, a number or a seq that throws lazily, alone; or a vector, then a clamped Scale | 0 / 0 | 0 / 0 | "Safety error: output off" (finding 2) |
| A seq that throws lazily, then a Scale with its clamp off | 0 / 144 | 0 / 144 | "Scale skipped", a warning. The seq throws once, then reads as empty, so it counts as a chain with no points: the outline alone, as for nil |
| `:items 5` | 0 / 0 | 0 / 0 | the same (finding 2) |
| A Frame whose array is too short | throws in the sanitizer / 0 | the same | a show: the engine's error and an empty frame (*Read*, `recover!`); the pattern: the safety error |
| An effect gives nil | 0 / 144 | 0 / 144 | OK. The contract says so; 144 is the outline alone |
| One effect throws, in its factory or at a point, an Error or StackOverflow too | 2 / 523 | 2 / 523 | "X skipped", a warning (question B) |
| An item that isn't a map, `:items` text or a map | 0 / 0 | 0 / 0 | the unknown-effect error |

- **First frame:** dark. The chain runs in the same call that makes the frame, and nothing carries over from the last one.
- **A leak of the marker is dark too** (*Read*): `chain-failed` isn't a frame, so `fill` or `hold-to-ceiling` would throw inside `guard-safety`.
- **Clears when fixed:** yes, in every row, on the next frame drawn.
- **Recovers by itself:** yes. A chain failing on alternate calls went 0, 2, 0, 2 lit (the pattern 0, 523, 0, 523), and its error came and went with it.
- **Load meter:** the averaged fps stayed 10,000 through a failed frame, with no NaN or infinity.
- **Switching:** pattern to show and show to pattern each run the chain again. E-STOP over the pattern, and idle, clear the error; Identify's dark flash and a tick that composes nothing keep it (*Read*, `undrawn`).

## The idle laser that reads OK

**No worse than before, and right to leave.**

- The status is the same as before: `undrawn` cleared `[:projector-effects id]` at the base too. What changed is the start of the show: dark with an error, where it was an uncalibrated picture with an error.
- Only an add-on can cause it, as far as I found: an effect that returns no Frame, before one with its clamp off. Every unreadable or unknown chain reads as an error while idle.
- Finding it while idle means running the chain. `config-errors` is pure and runs on the status thread four times a second; running add-on code there would be worse, and a chain can throw on some frames only.
- Show test pattern or Identify finds it before a show: dark, with the error. The card goes back to OK when they stop.
- The doc must say so: finding 1.

## Findings

### 1. should-fix · The doc now promises what the idle case breaks · *Ran*
- **Where:** `docs/FORMAL_VERIFICATION.md:177`, P4: the status "is OK only when the laser's settings have no such cause", where the causes are P2's. This diff added P2c (a chain that throws as a whole) to P2.
- **Wrong:** a readable chain that throws is such a cause, in the settings, and an idle laser with one reads OK. The model leaves it out on purpose (`SafetyStage.tla:275`: `SettingsCause` has `UnreadableOn`, not `FailsOn`), and SKILL.md's P4b row is worded correctly.
- **Why it matters:** someone reading the promises would trust an OK card before a show.
- **Fix:** add to P4b: "except a chain that can be read and throws only when it's drawn: idle, that laser reads OK until something is drawn". Name it in SKILL.md's "Left out" list too.

### 2. nit · Some failed calibrations are reported as a safety-zone error · *Ran*
- **Where:** `backend/multi_engine.clj:121-136`, `calibrate` and `run-chain`. `(seq items)` is outside `run-chain`'s try, and a chain that returns something other than a Frame isn't checked there. Both throw later, inside `guard-safety`.
- **Wrong:** the laser is dark, but the card says "Safety error: output off", which points at the zone. The same add-on fault reads as a calibration error once a later Scale has its clamp off. The model's `unreadable` chain reports `[:projector-effects id]` only, so `:items 5` differs from it. This was so before the change.
- **Fix:** inside the try, take `(seq items)` and call `(frame/n out)` on the result. It only moves the throw earlier, so nothing new can light.

### 3. nit · "The chain works again on a later frame" has no test · *Read*
- **Where:** `test/laser_show/backend/calibration_dark_test.clj:97`, `a-calibration-chain-that-throws-darkens-the-laser-test`. It recovers by emptying the chain, never with the chain unchanged.
- **Why it matters:** remembering a failure by the chain's identity would, as I read them, pass these tests and keep a laser dark after one bad frame.
- **Fix:** an effect that throws on demand, drawn bad, good, bad, with the status checked each time. Add pattern to idle, which should clear it.

### 4. nit · The error can outlive its fix while a show plays elsewhere · *Ran*
- **Where:** `backend/multi_engine.clj`, `show-frame`'s `(when guarded …)`. Show the pattern on a failing chain, stop it, and empty the chain while a show plays that never reaches this laser. The card still says "Its calibration failed, so it stays dark".
- It clears at the next frame drawn there, or when the show stops. An unknown effect did the same before, and FS5's fix chose it.
- **Fix:** none needed; add it to the as-built's "Known" list.

### 5. nit · `calibration-error` catches Exception, not Throwable · *Ran*
- **Where:** `backend/multi_engine.clj:74`, `calibration-error`. A StackOverflowError gets out of `status-errors`, so `status` throws and no laser's status is published (`publish-status!` only logs).
- I couldn't reach it from a file: the EDN reader overflowed at 3,000 levels, and `flatten-chain` was still fine there.
- **Fix:** catch Throwable, as `run-chain` does.

## For the owner: outside D12, not blocking

**A. A calibration record that isn't shaped like one is ignored, and the laser lights uncalibrated.** *Ran.* `{:p 5}`, `{:p [effects…]}` or a misspelt `:items` in a rig file passes `valid-rig-document?`, the engine reads no items (`chain-of`), and the card says OK. It takes a damaged or hand-edited file. A zone with an unknown key goes dark. The same as before this change.

**B. One effect that fails still leaves the rest lit.** *Ran.* A Corner Pin whose `:tl-x` is text is skipped, and the laser draws without it under a warning, "Corner Pin skipped". The harm is the one D12 is about, and this is the likelier failure. The contract keeps it on purpose, and the zone still clips it. Should a skipped calibration effect also go dark?

## Checked, no finding

- A chain that throws on some frames makes the laser flash dark. `ok!` drops the entry each time, so each failure logs its stack again (*Read*). Both are in the as-built, and the logging is as before.
- An .ild export of a failing chain is dark and says nothing, as for an unknown effect (*Read*).
- A stale "X skipped" can't show beside the error: `projector-status` reads it only when nothing is an error (*Read*).
