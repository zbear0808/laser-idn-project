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
| `9e0fcb16` | Review R1 finding 1: an MTC jump keeps the show lit |
| `1ff2e0d4` | R1 findings 2 to 4, R4 nit 6: one fader rule for `step` and Learn |

Each fix's commit body records its red run.

## How it works
- **1.6 and 1.16, one rule in `osc/step`:** an address that ever sent a value above 0 other than exactly 1 is a fader. Unmapped, a fader presses only on a rise from 0; a button presses on every 1. `step` marks a fader's events `:fader?`, and Learn refuses the mark. Mapped addresses are remembered too. The memory goes with the server.
- **A fader's moves above 0** go out as a control change with only `:path`. The proposal said "sends nothing in between", but OSC modulators and fader bindings read that value.
- **Integers:** 0 and 1 are off and on until the address sends a value above 1. From then on its integer 1 is 1/127, so 3, 2, 1, 0 falls steadily. An XY pad's two axes share this.
- **1.8, MTC:** a full frame sets `:located?`: `timecode-hub/position` holds the located time, without freewheel, until a quarter-frame comes, and time runs from that one. The sync is kept, so a jump while running stays lit in the same episode. LTC and Art-Net decoders never set it, so they read as before.
- **1.7:** `midi-clock/new-tempo` says whether the clock's tempo should replace the BPM; the show clock then sends its status, at most every 250 ms.
- **Trigger walk:** the OSC handler now lives as long as its server. New I-6 (an address presses exactly when that rule says, so a missing press fails too), a toggle cue on the fader, two mapping steps, I-2 also after a filter or mapping change, and the learn uses `learn/takes?`.

## Fix round
`a647b852` pressed only on a rise from 0 for every address, so Companion's `/x 1` pressed once and then never again. The integrator refined the rule to the one above; 05 M1 step 5's "at most once per rise" now holds for faders only.

**Reviews (R1, R4):** `4c501d1a` read every full frame as a stop, so a jump went dark for eight quarter-frames and began a new episode. The fader rule knew only values between 0 and 1. Both are fixed as above.

## Limits
- An address whose first value above 0 is the integer 1 reads it as full: an integer fader's first ever move up from 0, slowly, gives one message at full (and can be learned at it). After any value above 1 it can't happen again until the server restarts.
- A button that sends 127, or any other value but 1, counts as a fader: Learn skips it, and it presses again only after a 0.
- A locate within 100 ms of the last quarter-frame still reads running, held at the located time, until those 100 ms are over. If a jump takes over 100 ms to send its next quarter-frame, the show goes dark and a new episode starts.
- A fader first heard at exactly 1.0 that resends 1.0 before it has moved still reads as a button.
- The press rule covers unmapped addresses only, as 05 M1 says. A mapped note or trigger still presses on every message above 0.
- 05 M1 step 4 (clear an address on `:trigger/retire :osc`) wasn't in the items and isn't built.

## Checks
- Focused unit namespaces (input, triggers, walk, show clock and its replay, one-at-a-time, comments, or-defaults): 343 tests, 2,649 assertions, green.
- `timing-handlers-test`, `settings-autosave-test`, `subs.input-test`: green.
- Headless UI, `settings-test` and `midi-clock-settings-test`: 13 tests, green.
- Trigger walk with seeds 1 to 12: green. The 200-seed sweep is the integrator's.
- kondo on `src test scripts`: clean. Reflection check: at its baseline.
- Deslop pass: nothing to change.
- Fix round: 15 focused namespaces, 247 tests, 1,807 assertions, green; the walk again on seeds 1 to 12; kondo on `src test` clean.
- Review round: 21 focused namespaces, 359 tests, 2,766 assertions, green; the walk on seeds 1 to 12; kondo on `src test` clean.
- Not checked with real controllers, a DAW or an MTC source.
