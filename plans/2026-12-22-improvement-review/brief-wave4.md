# Wave 4: shared brief for the lanes

Base: `improvement-review/wave4`. Lanes: `improvement-review/w4-<lane>` in `../laser-idn-worktrees/improvement-review-w4-<lane>`. Read `00-overview.md`'s Start here (the owner's second answer) and § 5 first.

| Lane | Items | Owns |
|---|---|---|
| hosts | D10 taken back (B): a broadcast or multicast address is **allowed** as an IDN host, with a warning | what `as-built-w3-hosts.md` lists, `routing/rig_check.clj` and its row |
| brightness | D19: fader 1 has the last word | `services/frame_service.clj`, `animation/`'s faders and chains, `timeline/` where the recorded fader is read, their tests |
| inputs | D21: SHOW LOCK refuses a learn that would take another cell's or show's control, with a notice; an unused control can still be learned. 2.5 (05 M3, M4): MIDI Clock keeps the beat, LTC stamps count queued audio | `events/show_lock.clj`, `input/`, `events/handlers/input.clj`, `events/handlers/timing.clj`, `services/show_clock.clj` |
| calibration | D23 (safety stage): a laser goes dark, with an error that says why, when one of its calibration effects fails, or when its saved calibration has the wrong shape | `backend/multi_engine.clj`, its tests, the `verify-safety-stage` skill, `docs/FORMAL_VERIFICATION.md` |

- **hosts:** the owner: "I don't mind potentially using broadcast addresses." Sending to one works again on every path and OS (`SO_BROADCAST` on for such a host), typed, pasted, scanned or from a file. In place of the refusal, a warning that never blocks: on the card's check line, in Add Manual under the field (Add stays on), and as a Check rig row: every unit that takes the packets draws this laser's picture, whatever its own zone says. Keep what is still useful (the address arithmetic, one interface reader, the socket-leak fix, a name that fails at open); delete the rest and its docs, with no option or flag left behind. LSPS stays as it is.
- **brightness:** a cell mixing the Master with other effects, and a show's recorded fader 1 with a live colour cell, are the two cases (`review-wave1-r3-frames-views.md` S2, `as-built-frames.md`). Write what fader 1 dims, in which order, as examples first, live and recorded together included: the recorded and the live fader must not both be lost, nor one applied twice. The preview shows what is sent. Contact sheets before and after; the scorecard before and after.
- **calibration:** the owner's yes (2026-12-23) covers exactly this: "Everything else we can approve", said of D23's ★. The rules of `brief-wave3.md` for the calibration lane hold: contract and pins first, the model red then green, `Safety-reviewed:` trailers naming D23, no light anywhere it wasn't. A disabled effect is not a failure. Say what a dimmer or an add-on effect that fails does. If `test_pattern_pin.edn` or another safety golden would have to change, stop and ask.
- Focused tests only, no timings, no `git stash`, no edits to the overview. As-built note: `as-built-w4-<lane>.md`.
