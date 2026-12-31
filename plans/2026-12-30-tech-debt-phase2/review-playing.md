# Review: playing (05-playing.md)

**Read at:** `tech-debt-phase2/integration` `ee4da8581`, which contains `tech-debt-phase2/playing` `69a98ee55`. Diff: `tech-debt-phase2/plan...tech-debt-phase2/playing`.
**Ran:** one headless probe, 19 event sequences and an undo case through `events/handle-event-pipeline`, on this tree and on `tech-debt-phase2/plan` (before), under the slot lock. It has no show clock: Record got a fixed clock snapshot. No test namespace was run.

VERDICT: land after fixes

No blocker. F1 is a regression. F2 and F3 behaved the same before this lane; they are the cases left where a show lights or goes dark against the plan's rules.

## Findings

### F1 · should-fix · Undo of a new show leaves ⏯ and the table's Space dead (*Ran*)

`events/handlers/history.clj:79` (`prune-active-cues`), `events/handlers/shows.clj:467`

Create a show, Space in the editor, Undo until the show is gone, then ⏯ in Now Playing.

| | Hand show after Undo | ⏯ |
|---|---|---|
| Before | none | plays the first show |
| Now | the show that no longer exists | nothing, and no notice |

The editor's Play now sets `[:ui :shows :manual]`. Undo ends the show's run but keeps `:manual`, and `handle-toggle-play` returns the state as it is when `:manual` names a missing show. It stays dead until another show is played by hand or ⏭ is pressed. `remove-show` (`shows.clj:337`) already clears `:manual`; Undo and Redo don't. The hole was there for a show played from the table, but the editor is where a new show is normally played first.

**Fix:** in `handle-toggle-play`, treat a missing hand show as none and fall through to the pick. That also covers Redo of a delete.
**Test:** a row in `shows_handlers_test/play-rules-test`: play, undo the creation, ⏯ plays another show. No test catches it today.

### F2 · should-fix, there before · Record after Stop lights the shows Stop was holding (*Ran*)

`timeline/recording.clj:288` (`start-plan`, mode `:stopped`)

| Steps | Lit before | Lit now |
|---|---|---|
| toggle key plays C, Stop, Record on A | A and C | A and C |
| toggle key C, table B, Stop, Record on A | A, B and C | A and C |

Every other start that opens a stopped transport goes through `activate-cue`, which lets go of what Stop held, so it plays alone. Record writes the intent itself and sets `:playing?`, so C comes back on with nobody pressing it. `take-hand` removes only the hand show. The transport walk doesn't send Record, so its "plays alone" check never sees this.

**Fix:** in mode `:stopped`, when the transport is stopped and neither BLACKOUT nor E-STOP is on, let go of the other intents (`cue-timing/let-go`) before writing Record's.
**Test:** a row in `recording_handlers_test/record-start-plan-test`.

It isn't this lane's regression, and `as-built-playing.md` doesn't list it as left. If it waits, track it with this line.

### F3 · should-fix, there before · With two keys down, a hand Play in between makes the first release end the show (*Ran*)

`events/handlers/timeline.clj` (`handle-release`), `events/handlers/shows.clj` (`handle-play`)

K1 down, K2 down, table Play on A, K1 up: A goes dark with K2 still down. The table's Play starts a new run that neither key's activation names, so `holds/held?` is false at K1's release.

This follows § 7's last row ("a hand start's run is no key's hold, and the release still ends it"), but that row has one key. With two it contradicts § 4 ("plays until both are up") and D7 ("it stays on until every key is up"). Cues do the same: `a-cue-plays-until-every-hold-on-it-is-let-go-test` pins it for a click.

**Fix:** on release, leave the show on while another While-held activation still targets it, whatever its run; the last release ends it. A hand start still isn't a key's hold for `take-hand` or the hold limit. If the owner prefers the cue rule as it stands, add the two-key row to § 7 instead.
**Test:** a row `[k1+ k2+ (table a) k1- k2-]` in the same test's show table.

## Checked, no finding

| Case | Result |
|---|---|
| Table A then editor B; Record on A while B plays by hand | one hand show, the last (*Ran*, Record; *Read*, the rest) |
| Hand Play of B during a take on A | B alone, and the take is asked to stop (*Ran*) |
| BLACKOUT, then Record on A, then Play | dark until Play; then A without B (*Ran*) |
| Record on A, then BLACKOUT or Stop, then Play | A alone comes back (*Ran*) |
| Record on A, then E-STOP, then Play | dark, nothing in play, Play refused (*Ran*) |
| Toggle key on a show played by hand | stops it, also in BLACKOUT, and Play doesn't bring it back (*Ran*) |
| K1 joins A played by hand, BLACKOUT, table B | A returns with B while K1 is down, and ends at its release. Before, B alone. It is § 4's While-held exception (*Ran*) |
| K1 joins A played by hand, BLACKOUT, K1 up, Play | A stays off (*Ran*) |
| Pause under one or two keys, then a second key or the releases | plays until the last is up (*Ran*) |
| Lost release | the limit ends the run the key holds; a later hand start plays on, as the as-built note says (*Read*) |
| "Any cue start" | one each for table, editor, toggle key, While-held key and a restart from the table; none for resume, a joining key, the main Play or Record (*Ran*). None for a seek or under E-STOP (*Read*) |
| Integration with the other lanes | the merged transport code is the lane's, unchanged (*Read*) |

## Small thing for the plan

A paused show, then Stop, then Record: the session starts but the output stays dark until Play, because mode `:paused` only unpauses (`recording.clj:299`). Same before (*Ran*, with a toggle key's show also held). Worth deciding with F2, since both are what Record does to a stopped transport.
