# As built: input lane (1.6, 1.7, 1.8, 1.16)

All four items are in. All findings still held at the lane's base (`35b3104f`).

| Commit | Item |
|---|---|
| `a647b852`, then `e36026bd` | 1.6: an OSC fader presses only on a rise from 0, a button on every 1 |
| `c76a3529` | 1.7 |
| `4c501d1a` | 1.8, QW4 |
| `69d0f0b6` | 1.8, QW3 |
| `68304dfa` | 1.16: M1 steps 2 and 3, in one commit |
| `5ba8eea9` | `follow-clock-tempo` uses `midi-clock/new-tempo` (fix round) |

Each fix's commit body records its red run.

## How it works
- **1.6:** an unmapped address is a button until it sends a value strictly between 0 and 1, and every 1 presses. From then on it is a fader and presses only on a rise from 0. `osc/step` is pure; the server's handler keeps the addresses above 0 and the faders, so both go with the server. A fader's moves above 0 go out as a control change with only `:path`. The proposal said "sends nothing in between", but OSC modulators and fader bindings read that value.
- **1.7:** `midi-clock/new-tempo` says whether the clock's tempo should replace the BPM; the show clock then sends its status, at most every 250 ms.
- **Trigger walk:** the OSC handler now lives as long as its server. New I-6 (an address presses exactly when that rule says, so a missing press fails too), a toggle cue on the fader, two mapping steps, I-2 also after a filter or mapping change, and the learn uses `learn/takes?`.

## Fix round
`a647b852` pressed only on a rise from 0 for every address, so Companion's `/x 1` pressed once and then never again. The integrator refined the rule to the one above; 05 M1 step 5's "at most once per rise" now holds for faders only.

## Limits
- A fader first heard at exactly 1.0 that resends 1.0 before it has moved still reads as a button.
- An integer fader sending 0–127 reads 1.0 at the value 1, then 0.016 at 2. This follows from D8's "integers 0 and 1 read as off and on"; the integrator accepted it.
- The rule covers unmapped addresses only, as 05 M1 says. A mapped note or trigger still presses on every message above 0.
- Learn skips a mapped note between 0 and 1. A mapped trigger carries no value, so it is still learnable at 0.4.
- 05 M1 step 4 (clear an address on `:trigger/retire :osc`) wasn't in the items and isn't built.

## Checks
- Focused unit namespaces (input, triggers, walk, show clock and its replay, one-at-a-time, comments, or-defaults): 343 tests, 2,649 assertions, green.
- `timing-handlers-test`, `settings-autosave-test`, `subs.input-test`: green.
- Headless UI, `settings-test` and `midi-clock-settings-test`: 13 tests, green.
- Trigger walk with seeds 1 to 12: green. The 200-seed sweep is the integrator's.
- kondo on `src test scripts`: clean. Reflection check: at its baseline.
- Deslop pass: nothing to change.
- Fix round: 15 focused namespaces, 247 tests, 1,807 assertions, green; the walk again on seeds 1 to 12; kondo on `src test` clean.
- Not checked with real controllers, a DAW or an MTC source.
