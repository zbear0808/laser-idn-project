# Review: lane `holds` (1.4, 1.12, 1.3, 1.11)

At `47950b0ad`, `tech-debt-sweep/integration`. One should-fix, two nits.

## Findings

### 1. should-fix · A lost HIT release keeps HIT lit for as long as a second key is tapped
`src/laser_show/events/handlers/triggers.clj:152-157` (`release-key`), `:182` (`starts-role?`), `src/laser_show/triggers/bindings.clj` (`hold`). *Ran* for HIT; *Read* for ACCENT and FLASH, which take the same path.

- **Case:** HIT is on keys H and J. H's release is lost (a dropped note-off). J is then tapped.
- **What happens:** J's release sees H's activation and does nothing, so HIT stays on between taps. In the probe, H's release was lost and J tapped 200 times over 160 s: the cue was lit after all 200 releases, in `:gate` and in `:decay`. On master (*Read*, not run) the first J release ended it.
- **The 60 s limit doesn't end it.** Each J press gives the HIT pulse a new id (`engine/pulse-press`), and the show clock times the new id from zero (`pulses/stamp-one`). The watchdog fires only after 60 s with no tap.
- **Forgetting old keys doesn't help.** `starts-role?` drops H only when nobody holds the role, and here H still "holds" it.
- **What ends it today:** pressing and releasing H again, BLACKOUT, E-STOP, clearing the control, or 60 s without a HIT.
- **Why it matters:** this is a new way for light to stay on. `as-built-holds.md` says a lost release lasts "until the hold limit"; that is true for a While-held key, whose `:at` never moves, and false for a role.
- **Fix:** give a HIT, ACCENT or FLASH activation its own `:at`, and let `:trigger/expire` drop it at the limit, releasing the role if no other key holds it.
- **No test catches it:** the trigger walk's I-7 covers only While-held activations. Add the row to `a-cue-plays-until-every-hold-on-it-is-let-go-test` (H down; J down, up; H's limit passes; off), and extend I-7 to roles.

### 2. nit · HIT and ACCENT down on one cue: one release ends it under the other
`src/laser_show/vibes/engine.clj` (`start`, which calls `pass-to-keys` and not `pass-on`). *Ran.*

- HIT down, ACCENT down on the same cue, ACCENT up: dark while HIT is still down. A cue has to be in both pools. Master does the same (*Read*).
- § 11 lists this for FLASH and HIT only, while `holds.clj`'s docstring says the cue "plays until the last lets go".
- The walk's I-8 can't see it: it counts a role as holding only when its voice names the current run, and the second press has already made the first voice stale.
- **Fix:** add HIT and ACCENT to the § 11 line and correct the docstring. Or pass the run between roles too, which also covers FLASH.

### 3. nit · What a recording captures of a shared cue changed, and nobody named it
`src/laser_show/timeline/recording_capture.clj:44-53`, through `holds/pass-on` and `stop-voice`. *Ran*, on the always-on log; the clips are *Read* from `recording_takes.clj`.

| Played | Logged now | On master (*Read*) |
|---|---|---|
| key down, HIT down, HIT up, key up | HIT's press ends at HIT's release; its voice ends at the **key's** release | the voice ended at HIT's release |
| HIT down, key down, key up, HIT up | HIT's voice ends at the key's press and a **second** HIT voice starts there | one voice, ended at the key's press |

Both match the light, so I'd keep them. But the clip on the HIT track can now outlast the HIT press, and one press can leave two clips. **Fix:** say so in the as-built note, and pin the first row in an existing capture test.

## Checked, no finding

- **Stuck light, no lost release** (*Ran*): 6,000 random sequences of two keys and a pad on one cue, a key on another, HIT, ACCENT and FLASH on two keys each, and a key on an effect cell. 6,000 more added BLACKOUT, E-STOP, Stop, Play, clearing HIT's control, unbinding a held key, clearing or moving a cue, Undo, a vibe edit and a source retiring. Once everything was let go, no cue, effect cell, activation or role hold was left.
- **Light off too early** (*Ran*): the same kind of sequences without those extra events: no failure for keys with a pad, with HIT, or with FLASH (solo or not). HIT with ACCENT is finding 2.
- **BLACKOUT, E-STOP, Stop** (*Read*, and the lane's test): `cut-voice` ignores keys, so all three are dark at once.
- **Move, clear, replace, New, Open** (*Read*): a hold names the cue by id, so it follows a move. A clear drops its target and ends the run. A paste keeps the id, so the release still ends it. New and Open drop activations and playback together.
- **1.4** (*Read*): Save, Undo's owners and the release read the same `:switched?`, which survives a clear and its Undo.
- **SHOW LOCK** (*Read*): every list command reaches an effects cell through `:chain/set-items`, now compared before and after. Parameter, modulator and keyframe edits, and the `:reroute/*` events, were refused already. I found no Reroute edit that gets through.
- **1.11** (*Read*): `check-all` fixes one more refused show each round, so it ends, and it re-checks the shows before it. Preview, offset list and Apply share `apply-import`.

**Not run:** the lane's own namespaces, the 200-seed sweeps, UI tests. The probe is `/tmp/review-holds/probe/laser_show/zz_holds_probe_test.clj`; it now holds finding 1's run, and the random sequences were an earlier version of it.

VERDICT: land after fixes
