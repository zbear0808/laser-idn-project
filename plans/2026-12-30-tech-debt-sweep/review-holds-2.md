# Second review: lane `holds`, its fix round

At `1e19be3d4`, `tech-debt-sweep/integration`; mainly `572d40eff`. Finding 1 of `review-holds.md` is fixed. One nit, which needs no change before landing.

The probe runs events through the pure pipeline and calls the real `held-since`, `due-holds` and `due` once per simulated second. It is not the live show clock: it doesn't drop repeated reports as `due-reports` does, and a decaying cue's fade never finishes in it.

## Finding

### 1. nit · A key whose release was lost, pressed again and really held, keeps its old limit
`src/laser_show/events/handlers/triggers.clj`, `handle-input`'s repeat branch. *Ran*, for HIT, ACCENT and FLASH.

- H is pressed at 0 s and its release is lost. J is tapped at 30 s. H is pressed again at 50 s and held. The role ends at 60 s, 10 s into the real hold.
- The second press counts as a repeat, so `:at` stays at 0 s. Before this round the role would have lasted until 90 s, timed from J's tap (*Read*). While-held keys already work this way.
- It fails dark, the notice names the stuck key, and the next press works. Restarting `:at` on a repeat isn't a safe fix unless keyboard auto-repeat is told apart, or a held key would never reach its limit. I'd leave it and note it in § 11.

## 1. The first round's case, varied (*Ran*)

Each row ran for HIT, ACCENT and FLASH, in `:gate` and `:decay`. "Off" in `:decay` includes a tap's own fade.

| Case | Result |
|---|---|
| H lost, J tapped for 80 s | after H's limit, each J release ends it |
| Both releases lost, J 10 s after H | on past H's limit, off at J's |
| H's release arrives after its limit, J down | does nothing; J's release ends it |
| H's limit passes in BLACKOUT, then Play | stays dark |
| H's limit passes in E-STOP, then cleared, J tapped | dark until J; J's release ends it |
| H relearned to a cue meanwhile, J tapped | the relearn lets go of the role; J's release ends its own press |
| H really held past the limit, J tapped | off at H's limit, as one held key is; H's late release does nothing |

## 2. Random sequences with lost releases (*Ran*)

- **Stuck light:** 8,000 sequences, no failure. Keys and a grid pad on one cue, a key on another, HIT, ACCENT and FLASH on two keys each, and Perform's HIT pad, with about a third of releases lost. Half also had BLACKOUT, E-STOP, Stop, Play, clicks, relearning, clearing, moving, Undo and a source retiring. After 62 s more and a Play, nothing was lit but a clicked cue or a fading tap, and no role, pulse or activation was left.
- **Light off too early:** 12,000 sequences, no failure. A key that is down, and whose counted press is under 58 s old, always had its cue lit. HIT and ACCENT had different cues here, because of the § 11 leftover.
- A While-held key on an *effect* cell was left out: it has no limit, by design.

## 3. `go-estop` without `cut-voice`

Nothing is lost.
- ***Ran*:** at 320 E-STOP presses in those sequences I compared the state after it with the state when the voices are cut first, as before. Apart from fresh random ids and the undo history, which I left out, they were equal: `:playback`, pulses and `:vibe-runtime` included. Equal states also play the same after E-STOP.
- ***Read*:** `let-go-all` removes every intent and clears `:playing?` and `:active-cell`, which is all `cut-voice` did. The one thing it adds, `:chase-stopped`, is for a chasing show, which is never a vibe voice. `darken` still releases the pulses. Play is refused while E-STOP is on, and after it is cleared there is no intent to resume.

## 4. Two things that can end a role

They can't end it twice, or end a newer press.
- **Twice** (*Read*): both send `:vibe/release` with `:reason :watchdog` and a pulse id, and `stuck?` acts only while that pulse is still held. Whichever comes second does nothing. If the pulse watchdog goes first, `role-expired` finds the role not held and only drops the activation. The random sequences ran both orders within a tick.
- **A newer press** (*Ran*): I put a J press between `:trigger/expire` and the release it sends. The pulse id no longer matched, HIT stayed on, and J's release ended it.
- **A pad that took the role over** (*Read*): `role-expired` asks for a hold from `:input`, so a lost key's limit doesn't end the pad's.
- **A stale expire** (*Read*): it carries the press's `:at`, so it does nothing to a later press of the same key.

**Not run:** the lane's own namespaces, the 200-seed sweeps, the live show clock, UI tests. Probe: `/tmp/review-holds/probe/laser_show/zz_holds_probe_test.clj`; output: `/tmp/review-holds/out2.txt`.

VERDICT: land
