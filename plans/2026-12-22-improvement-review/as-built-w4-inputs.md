# As built: wave 4, inputs lane (D21, 2.5)

| Commit | Item |
|---|---|
| `c44b36b3` | D21: SHOW LOCK refuses a learn that would take another's control |
| `23e96295` | 2.5, 05 M3: a followed MIDI Clock keeps the beat |
| `3bf77394` | 2.5, 05 M4: LTC stamps count the audio still queued |
| the next one | Docstrings within their cap, `beat` without its unused `:grid`, this note |

Both 05 M3 and M4 still held at the base (`66bbba55`). Each commit body has its red run.

## D21 · How it works

- The lock runs the capture and compares the bindings. If a control now belongs to something else, nothing changes, the learn is over, and the notice reads "Learn refused, that control belongs to cue A1".
- **"Another cell's or show's" is read as any owner:** a cue, an effect cell, a show, a vibe pad, or the other fader.
- An unused control, or the target's own again, is learned as before. A pad that learns a new key still drops its own old one, locked or not.
- **Learn all** stops at a control it can't take and keeps what it had learned.

## M3 · How it works

- **The decoder** counts clocks from Start. Stop keeps the place, a Song Position Pointer moves it, and Continue goes on from it. A 500 ms gap while playing loses it.
- **The show clock** checks once a second (Link's interval and 2 % deadband) and moves the phase targets of the global clock and the grid cues, so they glide. A new Start, a known Continue, Retrigger or Stop is checked at the next tick.
- **No downbeat known** (joined mid-song): the beat the app has when following begins is kept, so it doesn't drift. Retrigger gives it a new one. The README says to tap first.
- **Start** asks for the old nearest-beat align only while the clock has no tempo yet, or isn't followed.

## Deviations

- **No `:shift` event.** The show clock moves its own runtime. The proposal's `:shift` has a fault, below, which corrections every few seconds would have shown often.
- **Song Position Pointer is read now.** The README said it was ignored. Without it a Continue after a locate would be put confidently on the wrong sixteenth.
- **MMC between Start and its first clock** used to drop the Start. It still takes the command's place, but the song's start is kept. The walk found it.
- Files outside the lane's list: `README.md`, `plans/2026-11-25-manual-checks.md` (H17 step 5, H18 step 4).

## Request: `animation/show_time.clj` (not this lane's)

`:shift` (Link's correction) sets each target to *current phase + offset*, so a cue still gliding to the beat loses its glide. *Ran:* a run at 0.0 with target 0.5, shifted by 0.03, gets target 0.03 and stays half a beat off the others. In `apply-request`:

```clojure
:shift (let [{:keys [phase-offset phase-offset-target]} (:global runtime)
             delta (- (+ (double phase-offset) (double (or (:offset request) 0.0))) (double phase-offset-target))
             move #(update % :phase-offset-target (fn [target] (+ (double target) delta)))]
         (-> runtime
             (update :global move)
             (update :runs update-vals #(if (:timeline? %) % (move %)))))
```

`shift-target` then has no caller. Not built or tested. The `!runtime` docstring there should also list `:midi-beat {:key :offset :checked-ms}`.

## Limits

- A timeline show takes the clock's rounded tempo but isn't moved, as with Link, so it can still drift.
- A cue whose speed isn't 1 is moved by the same number of beats as the others, as with Link.
- A cue starts one tick behind the global clock's beat (`run-for` reads the last tick's): about 0.035 beat at 128 BPM. Older than this lane.
- A clock byte lost inside 500 ms moves the beat by 1/24 until the next Start.
- LTC: only Java's own queue is counted, not the interface's or the driver's.
- No DAW, MIDI port or audio input was used: H17 and H18.

## Checks

- Focused unit namespaces, green: `show-lock`, `history-handlers`, `events.core`, `timing-handlers`, `midi-clock`, `midi`, `ltc`, `ltc-property`, `devices`, `link`, `show-clock`, `show-clock-replay`, `show-time`, `trigger-walk`, `open-sweep`, `settings-autosave`, `recording-handlers`, `subs.input`, `comments`, `docs`, `or-defaults`.
- Headless UI, green: `midi-clock-settings`, `trigger-editor`, `perform` (37 tests).
- The MIDI Clock walk now checks the beat against a small model of the song. I ran it once on seeds 1 to 200 (green), which the brief leaves to the integrator; it takes seconds.
- kondo on `src test`: clean. Reflection: at its baseline.

## For the integrator

- `tick!` in `services/show_clock.clj` is on the `verify-safety-stage` Covers list, so the runner will list `23e96295`. It changes only phase targets, before the render; it adds no read of app state and no stage. The sync commit wasn't moved.
- The allocation scorecard wasn't run. Not followed, the tick gains one check; followed, one small vector a tick and the beat once a second. *Unverified.*
