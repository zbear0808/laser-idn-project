# Wave 4, calibration lane (D23): failure, errors and recovery

Read at `c6c79b4e`, diff `66bbba55..c6c79b4e`. Lens: each way a calibration effect or record fails, what the operator is told, and when it clears.

**Verdict: LAND AFTER FIXES.** No failure I tried lights the laser, and each clears as the contract says. The fixes are about the "says why" half of D23: one failure gives no reason anywhere (1), an export goes dark in silence (2), and a doc still promises the removed warning (3).

## What I ran

- `~/.cache/w4-cal-fail/probe.clj`: 20 chains through `projector-frame` and `sanitize-frame`, each as a show and as the test pattern, with the card's status and words; an effect failing on some frames; ten bad records through the handlers that could mend them.
- `~/.cache/w4-cal-fail/probe2.clj`: `ilda-export!` with four calibrations; the name shown for a renamed effect.
- `calibration-dark-test`: 19 tests, 629 assertions, green.
- **A mistake:** my first probe command used the `:test` alias, which ignored `-e` and started the whole unit suite. It was cut off at 280 s; no process or change in the tree is left. Anything timed on this machine around 19:43 to 19:48 may be off. I take no result from it.

## What each failure does (Ran)

Lit points, a show / the pattern. A working calibration gives 2 / 523.

| The chain | Lit | The card |
|---|---|---|
| Corner Pin with a text corner, text `:params`, or `:keyframes 5` | 0 / 0 | "failed at Corner Pin" |
| One that throws at a point, one that can't be made, and the pin | 0 / 0 | names all three, in order |
| An effect that overflows the stack | 0 / 0 | names it |
| Unknown beside a failing one | 0 / 0 | the unknown one only |
| An item with no `:effect-id` | 0 / 0 | "an effect this version doesn't have: nil" |
| Throws once, then works alone | 0 / 0 | "Its calibration failed, so it stays dark" (finding 1) |
| Gives a vector, alone | 0 / 0 | "failed", with the reason, unnamed |
| Gives a vector, then a good Corner Pin | 0 / 0 | "failed at Corner Pin" (finding 5) |
| Gives NaN at every point, or at every other one | 0 / 144, 1 / 328 | Streaming (finding 7) |
| Gives nil or `[]`, then the failing pin | 0 / 144 | Streaming, as the contract says |

## Findings

### 1. should-fix · An effect that throws once is dark with no reason, on the card or in the log · *Ran*
- **Where:** `src/laser_show/animation/effects.clj`, `run-chain`'s `(catch Throwable _ …)`; `src/laser_show/backend/multi_engine.clj:130`, `report-chain-failed!`'s `:else`.
- **Wrong:** the first throw is discarded. The effects then run one by one, all work, and nothing is reported under `[:effect id]`. The only record is "Its calibration failed, so it stays dark". My effect's message, "the real cause", is in neither the error map nor any log file.
- **Why it matters:** D23 is dark "with an error that says why". Before it, this laser was lit, so the lost exception did no harm. Now it can be dark on every frame with nothing to look for. It takes an add-on that keeps state, or a passing fault such as running out of memory. The as-built's "The log has each effect's own exception and stack" is untrue here.
- **Fix:** keep the Throwable in `facts` and return it from `chain-run`. In the `:else`, report an `ex-info` with its message and with it as the cause, as `run-chain`'s own catch does. Only words change. `an-effect-that-throws-once-a-frame-is-dark-and-an-error-test` then expects the reason.

### 2. should-fix · An export through a failing calibration is a dark file and "Exported x.ild." · *Ran*
- **Where:** `src/laser_show/services/offline_render.clj`, `ilda-export!` (inside `without-reports`); `src/laser_show/events/handlers/ilda.clj:139`, `handle-exported`.
- **Wrong:** for the Corner Pin with a text corner the file had 0 lit points, against 1,260 with a working calibration. No error was recorded, and the handler's only success notice is "Exported …" at `:info`. `config-errors` is empty for it too, so an idle card reads OK: nothing in the app says it.
- A record of the wrong shape and an unknown effect give the same dark file. Their cards show an error, but only while the laser streams.
- **Why it matters:** this was so for an unknown effect already. D23 adds every failing effect, which used to export a picture. The user finds out when the file is played somewhere else.
- **Fix:** have `ilda-export!` return whether any frame was lit, and make the notice a warning when none was: "Exported x.ild, but every frame is dark: check the laser's calibration and safety zone". The live error map stays untouched. If this lane shouldn't own it, track it in the overview before landing.

### 3. should-fix · The driver docs still promise the removed warning · *Read*
- **Where:** `docs/OUTPUT_DRIVERS.md:222`: "after any warning of the app's own: `"Corner Pin skipped; Interlock open"`".
- **Wrong:** nothing makes that text any more. An add-on author reads this table.
- **Fix:** the sentence the as-built asks for. It is a request to another lane, so the integrator must make sure it lands with this.

### 4. nit · The error doesn't use the name the user gave the effect · *Ran*
- **Where:** `src/laser_show/backend/multi_engine.clj:110` and `:128`, `effect-name`.
- Of two Corner Pins, "Left mirror" and a failing "Balcony pin", the error says "failed at Corner Pin". The calibration list shows the given names (`calibration-effect-label`, `text/own-name`), and `distinct` hides that two have failed when both do.
- **Fix:** name an item by `own-name`, else by its effect's name.

### 5. nit · A good effect is blamed for an add-on's bad return · *Ran*
- **Where:** `src/laser_show/animation/effects.clj`, `run-stages` and `apply-pairs-one-by-one`: what a `:frame-op` gives isn't checked where it is given.
- An add-on that returns a vector counts as working, and the next effect throws on it. The card says "failed at Corner Pin" for a pin with nothing wrong. No built-in effect does this, as far as I read.
- **Fix:** `(frame/n out)` on what the op gives, inside the same try. It then fails under its own name.

### 6. nit · The operator isn't told how to mend a record, and more shapes than the as-built lists can't be mended · *Ran*
- **Where:** `src/laser_show/status/words.clj`, `laser-error` gives `:fix nil`; `src/laser_show/events/handlers/projector.clj:545`, `handle-projectors-add-effect`.

| Saved | Add an effect | Remove the laser |
|---|---|---|
| `5`, `"x"`, `[…]`, `{:items 5}`, `{:items ""}` | throws | clears it |
| `{:items {}}`, `{:items [5]}` | adds it, still dark | clears it |
| `{}`, `{:items nil}`, `{:itmes […]}` | mended | clears it |

- With `{:items 5}`, `chains/nesting-depth` throws (*Ran*), and the calibration list calls it as it draws (*Read*), so the laser's inspector probably can't be shown.
- Removing the laser also drops its safety zone and blocked areas. The as-built offers it as the way out without saying so.
- **Fix:** correct the as-built's list, and add the zone warning. A "Reset calibration" that writes `{:items []}` would be the real way out, as a later item. Only a damaged or hand-edited file gets here.

### 7. nit · Two behaviours missing from the as-built's "Known" · *Ran* (NaN), *Read* (the other)
- An effect that gives NaN hasn't failed: those points are dropped, the rest are lit, and the card says Streaming, even with every point gone. It was so before, and it is dark, not misplaced.
- An error outlives its fix while a show plays that never reaches this laser (`undrawn` isn't called). SKILL.md says so. It is likelier now, as an operator mends a pin mid-show and the card still says dark.

## The questions in the brief

- **Is the unknown effect that is reported only beside another error ever hidden?** Not on a card. Drawn live, `make-effect-stage` has just reported its own `[:effect id]`, so the condition is met. If it weren't, `status-errors` adds `config-errors`, drawn or idle. On an export it is hidden, as every failure is (finding 2).
- **Unknown beside failing:** the failing one shows once the unknown one is gone. Two steps, dark throughout.
- **When it clears:** on the next good frame, when the show stops, and under E-STOP over the pattern. A tick that composes nothing keeps it. An effect failing on alternate frames went 0, 2, 0, 2 lit, with its error coming and going: a flashing laser, as the contract says ("on the next frame").
- **An empty zone frame** composes to nothing, so it keeps the error. The as-built's "clears on a frame with no points" needs an earlier effect that empties the frame.
- **The removed `[:calibration id]` key and warning:** no reader is left in `src/` (*Read*). The card's `:warning` still carries the driver's own. `:calibration` in `rig_report`, `rig_file` and `subs` is something else. Only finding 3 is stale.
- **A driver's warning** ("Interlock open") no longer shows beside a failed calibration, since an error replaces it. That is so for every error.
- **A throw while the failure is being reported** is inside `run-chain`'s try, so it is dark too (*Read*).
