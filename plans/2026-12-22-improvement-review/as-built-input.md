# As built: input lane (1.6, 1.7, 1.8, 1.16)

All four items are in. All findings still held at the lane's base (`35b3104f`).

| Commit | Item |
|---|---|
| `a647b852` | 1.6: an unmapped OSC address presses only on a rise from 0 |
| `c76a3529` | 1.7 |
| `4c501d1a` | 1.8, QW4 |
| `69d0f0b6` | 1.8, QW3 |
| `68304dfa` | 1.16: M1 steps 2 and 3, in one commit |

Each commit body records its red run.

## How it works
- **1.6:** `osc/step` is pure; the server's handler keeps the set of addresses above 0, so it goes with the server. Between the rise and the 0, the value goes out as a control change with only `:path`. The proposal said "sends nothing in between", but OSC modulators and fader bindings read that value.
- **1.7:** `midi-clock/new-tempo` says whether the clock's tempo should replace the BPM; the show clock then sends its status, at most every 250 ms.
- **Trigger walk:** the OSC handler now lives as long as its server. New I-6 (a press only on a rise from 0), a toggle cue on the fader, two mapping steps, I-2 also after a filter or mapping change, and the learn uses `learn/takes?`.

## Open: a sender that never sends 0
With 1.6 as written, a button that sends only `/x 1` (Companion's action with an argument; `README.md:167`) presses **once**, then never again until a 0 arrives or the server restarts. Learning it uses up that one press, so its cue never plays. Before, each message pressed. A lost release (UDP) likewise costs the next press.
- Not changed here: the brief, 05 M1 and verify-b all say "only on a rise from 0", and 05 M1 step 5 makes it an invariant.
- Possible fix: also press when an address at full (1.0) gets 1.0 again. Moving faders still wouldn't flash. A fader that resends 1.0 at the top would, and I-6 needs the same exception.
- Workaround for the user: send no argument, or send 0 on release.

## Other limits
- An integer fader sending 0–127 reads 1.0 at the value 1, then 0.016 at 2. This follows from D8's "integers 0 and 1 read as off and on".
- The rise rule covers unmapped addresses only, as 05 M1 says. A mapped note or trigger still presses on every message above 0.
- Learn skips a mapped note between 0 and 1. A mapped trigger carries no value, so it is still learnable at 0.4.
- 05 M1 step 4 (clear an address on `:trigger/retire :osc`) wasn't in the items and isn't built.

## Requests for files this lane doesn't own
1. `events/handlers/timing.clj`: `follow-clock-tempo` repeats `midi-clock/new-tempo`'s conditions. Require `[laser-show.input.midi-clock :as midi-clock]` and make it:
   ```clojure
   (defn- follow-clock-tempo
     [state clock]
     (if-let [bpm (midi-clock/new-tempo state clock)]
       (assoc-in state [:timing :bpm] bpm)
       state))
   ```
2. `README.md:167`: replace the sentence "A press with an argument that no release follows, such as Companion's `/x 1`, still holds a vibe key or a While-held cue until a release comes." with: "An address without a mapping presses when its value rises from 0 and releases at 0, so a button must send 0 when it is let go: after `/x 1` alone, such as Companion's, it holds a vibe key or a While-held cue, and later `/x 1` messages do nothing until a 0 comes. Integers 0 and 1 are off and on. **Learn Control…** skips a control that sends values between 0 and 1: it is a fader." (Adjust if the open point above is changed.)

## Checks
- Focused unit namespaces (input, triggers, walk, show clock and its replay, one-at-a-time, comments, or-defaults): 343 tests, 2,649 assertions, green.
- `timing-handlers-test`, `settings-autosave-test`, `subs.input-test`: green.
- Headless UI, `settings-test` and `midi-clock-settings-test`: 13 tests, green.
- Trigger walk with seeds 1 to 12: green. The 200-seed sweep is the integrator's.
- kondo on `src test scripts`: clean. Reflection check: at its baseline.
- Deslop pass: nothing to change.
- Not checked with real controllers, a DAW or an MTC source.
