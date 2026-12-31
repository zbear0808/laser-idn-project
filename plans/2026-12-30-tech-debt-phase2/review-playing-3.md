# Review: playing, third look (round 2)

**Read at:** `tech-debt-phase2/integration` `2959360da`, with `9e4f2e080`, `7ee2ecbfb`, `45bc68384` and "Round 2" of the note.
**Ran:** fixed sequences and random walks through the event pipeline, in `/tmp/rev-playing3`. No show clock: hold limits and auto-advance are sent as the clock's own events, and nothing here drives timecode or a CDJ. No test namespace was run.

VERDICT: land after fixes

N1 and N2 are fixed. The new flag has one hole of the kind you asked about: a HIT pressed after Stop stays dark (P1). It is narrow, and it is a regression of this round.

## 1. N1, N2 and the walks (*Ran*)

- **N1:** K1 on A, table A, table B keeps A on until K1's release or its limit, with one key or two. The other earlier cases (Undo then ⏯, Record after Stop, paused then stopped) are still right.
- **N2:** a solo FLASH let go of after Stop lights nothing, and Play then brings back the bed and a HIT that is still down.

**Walks:** 600 of 120 steps with every check, then 1,500 of 150 and 400 of 500 with the known kinds let through. New among the steps: beds, solo and effects-only FLASH, VIBE taps and picks, auto-advance, edits of the bed and of HIT's pool, vibes removed and duplicated, a role's control cleared.

| Checked | Result |
|---|---|
| From Stop, BLACKOUT or E-STOP to the next press, nothing lights | held, but for a VIBE key already down at Stop (P3) |
| Stop, *something*, Play gives the same cues as *something* alone. *Something*: nothing, FLASH up, all role keys up, auto-advance, a vibe removed, a bed edit | no difference, at every playing step of 2,100 walks |
| With every key up or past its limit, nothing a key started is lit | held |
| The flag is never on while the transport plays, nor after New or Open | held |
| With the flag off, the same press lights the same cues | held for every press; not for what a press leaves to a later release (P1) |

With the old rule put back, the Stop/Play comparison fails in 49 of 59 walks, so it can fail.

The walks also reported a held cue dropped after Stop with its key still down, when a VIBE tap starts a bed. Any start after Stop lets go of what Stop held, so that isn't a finding.

## 2. `[:playback :stopped?]`, place by place

| Place | Flag | Right? |
|---|---|---|
| Stop; BLACKOUT and E-STOP, through the Stop they send | set | yes |
| Click, grid pad, key, hand Play, toggle key, vibe pick, Play | cleared by `wrap-dark`, as the result plays | yes (*Ran*) |
| Record | cleared after Stop; stays under BLACKOUT and E-STOP, where it lights nothing | yes (*Ran*) |
| A show that timecode or a CDJ starts | cleared by `wrap-dark` when it opens the transport | yes (*Read*) |
| E-STOP cleared | stays, with BLACKOUT on, until something plays | yes (*Ran*) |
| New, Open | reset with `:playback` | yes (*Ran*) |
| Undo, Redo | untouched: neither starts anything | yes (*Ran*) |
| The last held cue let go of after Stop | stays | yes: still nobody pressed |
| **HIT, ACCENT or a VIBE tap while a solo FLASH is down** | **stays: the press plays nothing yet** | **no: P1** |

## Findings

### P1 · should-fix, new in this round · HIT pressed after Stop under a held solo FLASH stays dark (*Ran*)

`vibes/engine.clj`: `press-pool` (the silenced branch), `start-bed` (the solo branch), `restore-ducked`

| Step | Lit now | Before this round |
|---|---|---|
| solo FLASH down, Stop | – | – |
| HIT down, and kept down | – (FLASH silences it) | – |
| FLASH up | **–**, with HIT down | HIT's cue, and the bed |

HIT was pressed after Stop, so by the rule it should light. `restore-ducked` sees only that the flag is on and starts it dark. The same happens to ACCENT, to a VIBE tap made under the FLASH, and after BLACKOUT with an effects-only solo FLASH. Pressing HIT again lights it. Solo is FLASH's default.

**Fix:** a press that FLASH silences is still a press. When it lands with the flag on, clear the flag and keep only what that press asked for in the silenced list; after BLACKOUT keep the whole list, since a start there brings back what was held. One small helper, used in the two branches above. Asking "is HIT held?" in `restore-ducked` isn't enough: a HIT down since before Stop must stay dark.

**Tests:** rows in the solo FLASH block of `a-cue-plays-until-every-hold-on-it-is-let-go-test`: `[f+ stop h+ f-]` lights HIT alone, and `[f+ stop h+ stop f-]` stays dark. The vibe walk can't see this: it checks only for light that shouldn't come.

### P2 · should-fix, there before, listed as left · The bed lights beside a cue clicked after Stop (*Ran*)

Solo FLASH down, Stop, click a cue, FLASH up: the bed lights beside the click. A hand Play and Record do the same.

**How likely:** rare with two hands and a working key, because FLASH is a short hold and Stop is a toolbar button. It is likelier when FLASH's release is lost: Stop, then a new cue, is what an operator would do about a stuck FLASH, and the bed then comes on by itself when the hold limit ends it, up to 60 s later. Unlikely in one show, but surprising when it happens.

**Is the fix as small as the note says?** Nearly: one condition in one place, but with two exceptions the note doesn't name. `wrap-dark` already clears the flag for every kind of start, Record and timecode included, so it can empty `[:vibe-runtime :duck]` there too, except when:

- the event is Play (the note has this one);
- BLACKOUT is on, since a start then brings back what was held, the bed included;
- the event is FLASH's own press, which has just filled the list.

**Do it with P1:** both say what a press after Stop does to the silenced list. I tried the two together in a patched copy, about 12 lines. P1 lights HIT alone, or HIT and the bed after BLACKOUT. The click, the hand Play and Record each stay alone, and Play still brings the bed back. In 1,200 walks the Stop/Play comparison and the check for leftover light stayed clean. 24 walks stopped on other checks. The cases I read were HIT lighting as intended, or a start letting go of held cues; I didn't trace every one, so run the lane's own walks on the real fix.

### P3 · nit, there before · A VIBE key down at Stop still switches when let go (*Ran*)

VIBE down, Stop within 600 ms, VIBE up before those 600 ms are over: the next vibe's bed lights after Stop. The note counts a VIBE tap as a press, but this one began before Stop. BLACKOUT and E-STOP forget a held VIBE; Stop doesn't. The window is too short to matter much. If you want it closed, have Stop drop `[:vibe-runtime :held :vibe]`.
