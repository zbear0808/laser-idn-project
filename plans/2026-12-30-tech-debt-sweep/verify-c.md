# Verify C · 08 #1, 12 #4, 03 #1, and the effect cell's on/off (08 #2, 04 F2)

Read at `120e3daba` (branch `tech-debt-sweep/review`). Paths are under `src/laser_show/`. *Ran* means headless probes outside the repo (`/tmp/verify-c-tds/`: `probe.clj`, `p2.clj`, `p3.clj`), which send events through `events/ordered-pipeline` in a plain `:dev` JVM: no app, no suite. In the tables, "down" and "up" are a key's press and release.

| Finding | Verdict | Severity | Fix |
|---|---|---|---|
| 08 #1 | Confirmed but overstated | Med (was High) | Step 1 needs three corrections; step 2 isn't justified yet |
| 12 #4 | Confirmed | Med | Right and small, but it must also change `vibes/refs.clj` |
| 03 #1 | Confirmed, and wider than written | Med | Right idea, but it misses the effect bank |
| 08 #2 against 04 F2 | n/a | n/a | Build neither now. Build 12 #4's fix. If the area gets more work later, 08 #2's model, not F2's |

## 08 #1 · A release doesn't check whose hold it ends

**Confirmed but overstated · Med · *Ran***

| Case | Lit after each step |
|---|---|
| A. key a down, b down, a up, b up | on, on, **off**, off |
| A, mirrored. a down, b down, b up (a still down) | on, on, **off** |
| B. While-held key down, HIT down on the same cue, key up | on, on, **off** |
| C. pad holds HIT, key down, key up | on, on, **off** (the hold's `:src` goes `:pad`, `:input`, none) |
| D. HIT on two keys: h down, j down, j up | on, on, **off** |

The code agrees: `release-key` (`events/handlers/grid.clj:52`) asks only whether the cue plays, and `engine/release` (`vibes/engine.clj:472`) only whether the role is held.

**Why Med.** Each case needs two controls held at once on one cue or role: two bindings, or a key and a pad. The light goes out, nothing is lost, and the next press brings it back. B is the likeliest, since a HIT pool can pick a cue that also has its own key.

**Wrong or missing in the text**
- **A test pins case A.** `triggers_test.clj:137`, "held twice, emptied, let go twice: a release ends the intent that is there", asserts that the first key's release ends the second key's run. The finding says it found no decision and doesn't name this test. It isn't an owner's ruling, but step 1 turns it red, so it must be changed on purpose.
- **Step 1 doesn't fix the mirrored case A.** With "the last press owns the cue", letting go of the second key still puts out light under the first. The cost the finding names ("light goes out under a finger that is still down") is only halved.

**The fix.** Step 1 is at the right place. Corrections:
1. **Don't put the key in `:src`.** `:src` is read as `:pad` or `:input` by `release-all` and `release-unbound` (`engine.clj:503-524`), `holds?` from `triggers.clj:114`, `pad-holds?`, and recording: `recording_capture.clj:13-31` logs it and `recording_takes.clj:610` tests it against `#{:pad :input :select}`. Add a separate field (`:key`) to the hold and leave `:src` alone.
2. **A new run can be left with no holder.** *Ran:* on a Retrigger cue, While-held key down, then a click, gives a new run. Today the key's release ends it. With the run check it would play on until something stops it. That matches the hold limit's rule (`still-plays?`, `triggers.clj:196`), but it is a behaviour change to state.
3. **Decide the rule first.** "Last press owns" is S. "On until every key is up" fixes both halves of A: on release, if another activation holds the same cue, leave it on. For cues that is a look through `:activations`, not a new table.

Step 2 (one hold table) is a refactor across about 8 files. These five cases don't need it. Leave it until something else does.

**Tests that hold it:** `triggers_test`, `trigger_walk_test` (I-1, I-3), `engine_fuzz_test`, `watchdog_test`.

## 12 #4 · A While-held key switches off an effect cell that was already on

**Confirmed · Med · *Ran***

| Case | Lit after each step |
|---|---|
| On by a click: FLASH down, up | on, on |
| On by a click: While-held key down, up | on, **off** |
| Master on: key down, up | on, **off** |
| Master on: a click | on (a click never switches it off) |

- With the Master's cell off, the effects the show draws no longer include it (*Ran*, `frame_service/show-grid`), so a show dimmed by fader 1 goes to full. No frame was rendered.
- `momentary-event` (`events/handlers/triggers.clj:17`) sends `:effects/toggle-key` with true, then false, and `toggled` (`events/handlers/effects.clj:18`) writes it as given.

**What the finding leaves out**
- **It was seen before.** `2026-12-22-improvement-review/review-wave2-r3-inputs.md` #2 says a release "sends `:active? false`, whatever the cell was before the press and whoever else holds it". That round removed the 60 s limit for effect cells and left the release alone. D20 reads "a bound key or MIDI button may still switch the Master off". I agree it doesn't clearly cover a release.
- **Cues do the same.** *Ran:* a cue lit by a click, then held and let go by a While-held key, goes off. There the press starts a new run, so its release ending that run is defensible. After this fix, cues and effect cells differ here. I think that is right, because an effect cell has no run and going off can mean more light.

**The fix is right, and I tried it.** I patched the probe so the press records `:switched? true` only when the cell was off, and a release without it does nothing:

| Case | Today | With the flag |
|---|---|---|
| On by a click: a down, up | on, off | on, **on** |
| Master on: a down, up | on, off | on, **on** |
| FLASH down, a down, a up, FLASH up (08 #1 E) | on, on, off, off | on, on, **on**, off |
| a down, b down, b up, a up | on, on, off, off | on, on, **on**, off |
| a down, b down, a up, b up | on, on, off, off | the same: off under b |
| a down, FLASH down, a up, FLASH up | on, on, off, off | the same: off under FLASH |

- **One file is missing from its cost: `vibes/refs.clj`.** `fx-owners` (`:99`) counts every `:trigger-effect` activation as an owner, and `give-back` switches off a restored cell whose owner has gone. *Ran:* a cell lit by a click; key down, another cell moved onto it, key up, Undo. It comes back **off**, today and with the flag. `fx-owners` must count only activations with the flag.
- **The last two rows** need the owner to hand the cell on. The engine already does this between a look and FLASH (`release-fx`, `take-fx`). Doing it for keys is a small second step, and only worth it if someone meets it.

**Tests:** rows in `triggers_test` (cell already on; the Master) and one in `refs_test` for the Undo. `momentary-effect-press-and-release` starts from a cell that is off, so it should stay green.

## 03 #1 · SHOW LOCK lets a list delete a Reroute in an effects cell

**Confirmed, and wider than written · Med · *Ran***

Show locked, one cell that is on, holding a Reroute and a Scale:

| Action | Result | Notice |
|---|---|---|
| `:chain/set-clamp-after` on the Reroute | refused | "Reroute edit refused" |
| Clear the whole cell | refused | "Clear cell refused" |
| List: Delete, Cut | the Reroute is gone | none |
| List: Enabled off on it, or on its group | it stops running | none |
| List: Ungroup | goes through, still runs | none |
| `:chain/set-items` that adds a Reroute, as Paste does | a second route runs | none |
| **Effect bank: add a Reroute** | **it runs at once** | **none** |

- **The bank is a second hole the finding misses.** `:effect-chain/add-effect-from-bank` (`events/handlers/effects.clj:155`) never sends `:chain/set-items`, and its namespace isn't in `chain-edit-namespaces` (`show_lock.clj:54`). The proposed fix would leave it open.
- **Why Med:** the performer has to open the cell's editor while locked. But it changes which lasers get the picture, and Undo is refused too, so putting it back means unlocking.
- **Is it meant?** `show_lock_test.clj:730` pins the refusal of `:chain/set-items` for a cue's Reroutes, and nothing I found allows it for an effects cell. `2026-12-04-tech-debt/10-event-contracts.md:201` lists the bank event as "allowed", describing effects in general, not a ruling on Reroutes. Refusing more is tightening; the show lock isn't in AGENTS.md's safety-stage file list.

**The fix.** Judging by before and after is the root cause, and the file already does it (`widens-a-zone?`, `changes-a-control?`). Two corrections:
1. **Cover both events:** `:chain/set-items` on `:effect-chains`, and `:effect-chain/add-effect-from-bank`. Run the handler and compare the cell's items, as `changes-a-control?` does.
2. **Compare what runs as well as what is stored.** Comparing only the Reroute items misses a group's Enabled box, because the item inside doesn't change. Compare the stored Reroutes (groups searched) and the running ones (`chains/flatten-chain`, which skips disabled items and groups). Collapsing a group and editing plain effects then still pass.

**Left over, cosmetic:** the list's first event has already cleared the selection, and Cut has already filled the clipboard, when the second is refused.

**Tests:** rows in `locked-reroute-edits-are-refused-test`: delete, group off, add from the bank (refused); collapse and delete a plain effect (allowed).

## The effect cell's on/off: 08 #2, 04 F2 or 12 #4

| | 12 #4's fix | 04 F2: a set in `[:playback :active-effects]` | 08 #2: work out what is lit |
|---|---|---|---|
| Fixes a held key switching off a lit cell | Yes | **No**: a release still removes the cell from the set | Yes |
| Fixes 08 #1 E (FLASH holds, a key taps) | Yes | **No** | Yes |
| Fixes a key's release under FLASH, or under a second key | No | **No** | Yes |
| Undo's special code | One filter in `refs.clj` | Some goes; `refs.clj` and a snapshot field stay | The owners go; some stays (below) |
| Save's `vibe-switches-off` | Stays | Stays, as a set difference | Goes |
| Size | S, about 2 files | L, about 12 files | L, on the tick path |
| Can change what is lit | Only by leaving a cell on | Yes | Yes |
| Decision needed first | No | No | Yes: what a click on a cell the vibe lit means |

- **F2 moves the flag but keeps the fault.** The trouble is several writers sharing one yes/no, and F2 still has one yes/no per cell. It tidies undo at L cost and fixes none of the behaviour above.
- **08 #2 is the right model, but it claims too much.** `:active?` would stay in the document as the user's switch, and Undo must still not reverse a performer's click. So `entry-equiv?`'s exception and `restored-effect-active` (`state/history.clj:93`, `:219`) stay. What goes is the ownership code: `fx-owners`, `give-back`, the snapshot's owners, `vibe-switches-off` and most of the engine's hand-over.

**What I would build:** 12 #4's fix, with the `refs.clj` filter. It is enough: it fixes the only case one person meets in ordinary use, and the Master one, which makes more light. What it leaves needs two holders on one cell and ends with the effect off until the next press.

**When to revisit:** if a fourth thing needs to switch effect cells, or another Undo ownership bug turns up, build 08 #2 and skip F2. The flag isn't wasted then: a While-held activation is one of 08 #2's inputs.

**Also seen, not in either report:** saving while a While-held key holds a cell writes the cell as **on** (*Ran*: `content.edn` has `:active? true`), because `vibe-switches-off` (`state/persistent.clj:182`) knows only the vibe engine's switches. Low. With the flag, it can write those off too.
