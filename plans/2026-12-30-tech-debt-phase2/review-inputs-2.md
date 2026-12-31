# Review: inputs (01), the fix round

Read at `tech-debt-phase2/integration`, `02f6b7ce1`. *Ran* means a headless probe outside the repo, with other agents busy. MIDI and LTC were fakes; OSC was the real server on loopback ports the probe held. I didn't re-run the lane's test namespaces.

All four earlier findings are fixed. One new should-fix and two nits.

## Findings

### 1. Should-fix: an LTC input that keeps dying relights a followed show again and again, BLACKOUT included

`input/devices.clj`: `check-dead-ltc!`, `try-ltc!`, `steady?`. This is more than the repeated notice the "Known limits" note describes, and it also happens below the one-second mark. *Ran.*

A valid 25 fps signal, real 3 s checks, a reader that dies after a fixed time, freewheel at its default 500 ms:

| Reader lives | Opens | What the timecode does |
|---|---|---|
| 1.5 s | 10 in 30 s | Runs about 1.9 s, stops about 1.2 s, every 3 s |
| 0.5 s | 3 in 60 s | Runs about 0.9 s at 0, 12 and 30 s: the quiet retries give a position too |

Each stop and return is a new timecode episode. By the existing rules a new episode:
- plays a show the operator had stopped by hand (`show-time-test/a-stopped-show-stays-stopped-until-timecode-enters-again-test`);
- ends BLACKOUT when nothing else is held. *Ran* on the handlers: `[playing? blackout?]` goes from `[false true]` to `[true false]`.

The owner accepted that timecode may end a BLACKOUT (`2026-12-28-timeline-user-walks/02-order.md`, E4), so one replug doing it isn't a finding. Here a bad cable undoes each BLACKOUT or stop within about 3 s, with nobody touching anything. Before P3 the input stayed lost until Refresh. E-STOP still holds, and choosing another source ends it.

**Fix:** retry by itself only once after a reader that lived under, say, 30 s. If the next one is short-lived too, stop, and say "keeps stopping: press Refresh". An input that isn't there or won't open keeps its 3 s tries, so a normal replug still comes back by itself. This can replace the growing wait (`wait-longer`, `:fails`, `:wait`). A longer wait alone only makes the relighting rarer.
**Test:** `an-ltc-input-that-stops-at-once-is-told-once-and-tried-less-often-test`, with a reader that dies after 300 chunks as a second case: the opens stop, and Refresh opens it again.

### 2. Nit: Refresh during a quiet retry says the input is open, and its death is never told

`input/devices.clj`, `open-ltc!`. *Ran*, with a reader that lives 60 chunks: after Refresh the state had `:open` set and no `:error`, and still did 30 checks later while the reader kept dying.

When the line is live, `open-ltc!` answers without clearing `:failed`, so the next death isn't news. Refresh has to land while a short-lived reader is alive. The fix for finding 1 needs to cover it: on Refresh, forget the failure even when the line is live.

### 3. Nit: a hand-edited `[:timecode :ltc]` that is a list stops every input from opening

`input/status.clj`, `clean-settings` and `saved-ltc-line`. *Ran:* `{:timecode {:source :ltc :ltc ("USB" 0 1)}}` passes `clean-settings`, then `wanted-devices` throws. `check-devices!` calls that outside `checked`, so by reading, MIDI and OSC aren't opened either and an ERROR is logged every 3 s. The app never writes such a value.

**Fix:** in `clean-settings`, put `[:timecode :ltc]` at its default unless it is a map. One row in `input-settings-contract-test`.

## 1. The four earlier findings

**OSC: fixed.** *Ran.*

| Case | Result |
|---|---|
| 300 direct tries at a held port | Threads 7 before and after, open files 61 before and after |
| 100 tries through the 3 s check, sped up | 3 more threads in all, no more files |
| Stop Server during tries | No try in the next 300 ms; off and not listening |
| Port changed to another held one during tries | Tried, and the notice names the new port |
| That port freed | Listening within about 20 ms at 10 ms checks; a real packet arrived as an event; the kept problem cleared |
| Port taken between the check and the bind, 30 times | 6 more threads just after, all gone 11 s later; no socket left |
| The app's own port closed and opened at once | 200 direct and 100 through Stop, port and Start: none refused |

The last row is macOS only. Windows and Linux are *unverified*.

**LTC that stops at once: fixed as reported.** 7 opens in 60 checks, told once. What is left is finding 1.

**Link's switch: fixed.** The derived value is merged last, and `:sync-enabled?` no longer survives a load.

**A MIDI list that fails: fixed.** *Read.* The check logs it once; Refresh and Connect catch it and answer.

## 2. The wait between LTC tries

*Ran* with checks 30 times faster; times below are for 3 s checks.

| Case | Comes back |
|---|---|
| Unplugged after working, plugged back | At the next check, within 3 s |
| Unplugged while failing, plugged back good | Opened at the next check; "works" shown about 1 s of reading later |
| Fixed during the longest wait, with no unplug seen | Up to about 33 s |
| Another input chosen, or MTC then LTC | At once |
| Refresh during the longest wait | At once |

Only the third row is slow, and Refresh gets round it, but the message doesn't say so.

## 3. Settings and the tempo source

**No saved setting is lost.** *Ran:* a file with every machine setting away from its default came back equal after load, save and load. It covered every key the defaults have, and `osc/default-mappings` survives whole. I read each writer under the seven cleaned maps, and none writes a key the defaults lack.

**Odd values.** *Ran:* missing, nil, number and vector sections go to their defaults, as do bad switches, latency and tempo source. Unknown keys go. A file that isn't a map never gets this far (`settings-file/read-file`). Two changes to know about, neither a finding:
- `:djlink {:enabled? "yes"}` used to read as on and is now off.
- The old `:sync-enabled? true` and `:clock-follow? true` don't carry over: the tempo source starts at `:manual`. The no-migration rule covers it.

**Every tempo sender works.** *Ran* through the app's own pipeline, SHOW LOCK off and on: both cards' events and the toolbar's toggle set the source, with no undo step and no unsaved mark. SHOW LOCK never refused these events and still doesn't. No bound control can choose the tempo source, before or now (`handlers/triggers.clj` has only tap tempo). Nothing in `src`, `test`, `dev`, `docs` or the skills still sends the two old events.

VERDICT: land after fixes
