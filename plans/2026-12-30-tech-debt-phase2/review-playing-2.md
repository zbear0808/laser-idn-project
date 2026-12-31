# Review: playing, second look (the fix round)

**Read at:** `tech-debt-phase2/integration` `77d2101da`, with `d6611bf11`, `fd618df17`, `4e2fc97e3` and the "Fix round" note.
**Ran:** two headless probes and a random walk written for this review, in `/tmp/rev-playing2`, through `events/handle-event-pipeline` and `events/ordered-pipeline`. No show clock: Record gets a fixed clock snapshot, and hold limits and cue ends are sent as the clock's own events. No test namespace was run.

VERDICT: land after fixes

The three earlier findings are fixed, and the new release rule held in every random sequence but one kind, which was there before this lane (N2). N1 is the one to fix before landing.

## 1. The earlier findings (*Ran*)

| Case | Now |
|---|---|
| F1: new show, Space in the editor, Undo, ⏯ | plays the first show; ⏭ does too, and ■ does nothing |
| F2: toggle key plays C, Stop, Record on A | A alone; with B played by hand as well, still A alone |
| F2 in BLACKOUT: B by hand, C by toggle key, BLACKOUT, Record on A, Play | dark until Play, then A and C. BLACKOUT keeps what is held, so C is right; B is replaced |
| F2 under E-STOP | dark, and Play is refused |
| F3: K1, K2 down, table A, one up, the other up | on, on, dark, in both orders |
| Paused, Stop, Record | A lights, and a toggle key's show held beside it doesn't |
| Paused, Record; paused, BLACKOUT, Record, Play | resumes; dark until Play, then A |

## 2. The rule for keys (*Ran*)

**Walk:** 3,000 walks of 150 steps and 400 of 600. Four cues (toggle, retrigger, While-held), two shows, fourteen keys, grid pads and vibe pads; two vibes with random pools, lengths, solo and bed. Steps: every kind in the brief, plus toggle keys, a source retired, a show deleted, a vibe switched, cue ends and hold limits. A fifth of the key releases are lost.

**After every step** it checks that:

- a release or limit leaves on whatever another While-held key is still down on;
- BLACKOUT, E-STOP and Stop are dark at once, and a later release lights nothing;
- from here, with every key let go, and again with every key past its limit, only what a click, a hand Play, Record or a toggle key started is lit, or a bed or a Sustain voice, which outlast their key by design.

**Result:** 3,309 of the 3,400 walks ran clean. The other 91 stopped early, and every shrunk case is N2: a solo FLASH let go of after Stop. No cue or show was left lit by a key that was up or past its limit.

**The checks can fail:** with the old rule put back, the first version of the walk fails within a few steps on cues, shows and FLASH. Without `hand-over`, the final version finds cues and shows left on for good. So `hand-over` is needed.

HIT, ACCENT or FLASH still down when a key's release ends their cue came up 106 times. The note lists it as left, so it isn't a finding.

## 3. K1 on A, table A, table B

**Yes, it breaks the rule as a user reads it.** The README says a hand Play stops the last show "unless a While-held key holds it". K1 is down on A, and A goes dark. The user can't see runs, and the result depends on things that shouldn't matter:

| Steps | A after table B |
|---|---|
| table A, K1 down, table B | stays on |
| K1 down, table A, table B | **stops** |
| K1, K2 down, table A, K2 up, table B | stays on |
| K1, K2 down, table A, table B | **stops**, with two keys down |

Since `4e2fc97e3` a hold is the key being down, for releases. `take-hand` is the one place that still asks about the run.

## Findings

### N1 · should-fix · Another show's hand Play ends a show a key is down on (*Ran*)

`timeline/playback.clj` (`take-hand`), `triggers/holds.clj` (`key-holds-run?`)

**Smallest fix:** in `take-hand`, ask `holds/key-holds?`, and when it leaves the old hand show on for that reason, call `holds/hand-over` on it. `key-holds-run?` then has no caller and goes.

**Both halves are needed.** With `key-holds?` alone, K1 (release lost), table A, table B, K1's limit leaves A on beside B for good, because K1 still names the old run. With `hand-over`, the limit ends A and says so.

I tried it by redefining `take-hand`: all four rows above stay on, K1's release or limit then ends A, and 1,000 walks found nothing but N2. After Stop, table B still lights B alone.

**Tests:** in `a-cue-plays-until-every-hold-on-it-is-let-go-test`, the row `[k1+ stop space (table b)]` now expects A and B. Add `[k1+ (table a) (table b) k1-]` and the same with `k1-limit`. The docstrings of `take-hand` and `holds`, and the note's second "as before" item, change with it. The README is right as it stands.

### N2 · should-fix, there before, not this lane's · Letting go of a solo FLASH after Stop lights the bed (*Ran*)

`vibes/engine.clj` (`restore-ducked`)

A solo FLASH held, Stop, FLASH up: the bed it had silenced starts, and the output lights after Stop. With a show also held by Stop, that start lets go of the show, though its key is still down. The same goes for a HIT or ACCENT that FLASH had silenced. The bed case gives the same result on `tech-debt-phase2/plan`. BLACKOUT and E-STOP stay dark, because they clear what FLASH silenced; Stop doesn't.

**Fix:** when FLASH's release finds the transport stopped with cues held, start what it silenced dark (`:dark? true`, as `blackout` does for the bed), so Play brings it back. Check that before FLASH's own cue is cut: a transport with nothing left in play is also stopped, and there the restore should light.
**Test:** the "dark at once, and the releases light nothing" rows of the same test, with a solo FLASH over a bed. They use HIT and keys only.

It needn't hold this lane, but it should be tracked: it is light coming on after Stop with nobody pressing anything.
