# Review: playing, last look (round 3)

**Read at:** `tech-debt-phase2/integration` `fe4706131`, with `2ce8cf9f6` and "Round 3" of the note. Master was merged into the branch as I started (`5ada07d51`), so everything below ran on that tree. Of the files this lane's playing rules live in, the merge changed only `timeline/recording_takes.clj`.
**Ran:** `dark_contract_test` (25 tests, 1,635 assertions, green), fixed sequences on this tree and on round 2's engine, and random walks, in `/tmp/rev-playing4`. The recording cases step the show clock; the walks don't, so there hold limits and auto-advance are sent as the clock's own events.

VERDICT: land

Stop letting go of FLASH closes P1, P2 and P3 at the root. There are two nits and three wording points. None holds the land.

## 1. P1, P2, P3 and `r24` (*Ran*)

| Case | Now |
|---|---|
| P1: FLASH down, Stop, HIT down, FLASH up | HIT lights at its press, alone, and stays |
| P2: FLASH down, Stop, click, FLASH up | the clicked cue alone; the same when FLASH's release is lost and its limit comes |
| P3: VIBE down, Stop, VIBE up within its tap | dark, and the bed stays held |
| `r24`, under Stop, BLACKOUT and E-STOP | green, with every column one at a time too |

## 2. The walks (*Ran*)

1,500 walks of 120 steps, up to 500 of 500 steps (a time limit stopped them early), and 1,000 of 150 with a vibe always current. New checks: a HIT, ACCENT, FLASH or click after going dark lights at once, or when the solo FLASH over it ends.

| Checked | Result |
|---|---|
| Nothing lights unasked after Stop, BLACKOUT or E-STOP | held, but for N1 |
| A press lights what it asks for | held for HIT, ACCENT, FLASH and VIBE. A click on a cue Stop holds switches it off, as it did before |
| Stop, *something*, Play gives what *something* alone gives, with FLASH let go of | no difference |
| Every hold ends by its release or its limit | held |

With `engine/stop` taken out, the Stop/Play comparison fails in most walks.

The other reports I read were my checks being too strict: a HIT or ACCENT pressed under a solo FLASH lighting when it ends, and a bed edit staying dark after an earlier press.

## 3. What Stop does now

| Case | Result |
|---|---|
| **A recording under way** | the take ends at Stop and is kept. Takes, clips and presses are the same as with round 2's engine, FLASH with a cue or effects only. The bed that joins the held cues at Stop leaves no stray clip (*Ran*) |
| BLACKOUT in a recording | the take goes on, as before (*Ran*) |
| **FLASH on a pad and a key at once** | Stop lets go of both. Neither release does anything, and Play brings back the bed (*Ran*) |
| The old key let go of while the pad holds a new FLASH | it ends the pad's FLASH. The same happens without Stop (*Ran*) |
| **FLASH or VIBE still down, released later** | nothing (*Ran*) |
| **FLASH or VIBE still down, its press repeats** | it counts as a new press: N2 (*Ran*) |

## 4. The note's descriptions

- **FLASH down, Stop, Play: right, but short.** FLASH's effects don't come back either, and what does come back is what it had silenced, the bed for one.
- **Stop, a solo FLASH with a cue, FLASH up: right for Stop.** Two things to add for the owner. Play doesn't bring the bed back afterwards either, since FLASH's start let go of what Stop held, as a HIT's does. After BLACKOUT the bed still comes back when FLASH ends.
- **The older case: real, for MIDI Clock and MMC alike, but wider than "a bed and nothing else".** It is any scene FLASH silences whole: a bed with a sustained ACCENT does the same. With a clicked cue also playing, Stop works. BLACKOUT works in every case. FLASH is solo with no cue by default, so this isn't exotic for someone who runs the app from a MIDI clock. If it is taken up, `apply-clock-command` could also obey Stop when `[:vibe-runtime :duck]` isn't empty. I didn't try that.

## Nits

### N1 · The first vibe press of a session, if it is a solo FLASH of effects only, lights the bed when let go (*Ran*)

No vibe is current yet (after launch or Open), Stop or BLACKOUT, effects-only solo FLASH down, FLASH up: the bed lights, and BLACKOUT ends. Round 2 kept it dark.

It isn't light from nowhere: the first press of HIT, ACCENT or FLASH makes the vibe current and asks for its bed, and here FLASH silences the bed until it ends. It is `r24`'s "a VIBE tap, FLASH up" in one key. But it does differ from the row "FLASH again, and up", whose world has already picked a vibe. If the owner wants it dark, `press-flash` can pass `(unasked state)` to `ensure-current`; not tried.

### N2 · A FLASH control that repeats its press while down lights again after Stop (*Ran*)

FLASH down, Stop, and the control sends another press with no release between: FLASH lights until it is let go. Before this round the repeat was ignored, because FLASH still counted as held. A VIBE that repeats switches the vibe on its release.

BLACKOUT has always behaved this way. It needs a control that resends its press, such as an OSC button that sends 1 again, so it is rare, and a repeat can't be told from a new press after a lost release. No change needed; the note could say so.
