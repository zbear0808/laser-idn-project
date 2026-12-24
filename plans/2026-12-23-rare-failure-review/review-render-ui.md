# Review of the merged cuts: render and ui

**At:** `81659eae`, against `origin/master`. **Scope:** the render and ui lanes (`as-built-render.md`, `as-built-ui.md`), and every place where a cut of theirs leans on another lane's.
**How:** all *Read*, except what is marked *Ran*. No mutation, sweep, UI suite or gate suite was run: other JVMs were busy the whole time.

## Verdict: LAND

No blocker and no should-fix. The nits below can go in with the gate's fixes or be left. The gate still owes three sweeps at 200 seeds: `TRANSPORT_FUZZ`, `VIBE_FUZZ` and `RECORD_FUZZ`. The first two walks have new worlds that nobody has swept clean, so they are the part of this area I can't vouch for.

## Nits

**N1. A docstring describes what can't happen now.** `src/laser_show/animation/cue_chains.clj:66`, `label`: "'Timeline' for a timeline cue an Open couldn't move". Open refuses such a file now. Fix: drop the clause, or say "a timeline cue with no preset and no name".

**N2. Dead grid-timeline code the lane left, beyond the `cue-domains` it names.** All of it is harmless.
- `state/persistent.clj:304` normalizes `[:chains :cue-chains]` as timelines straight after `checked-project-files` has refused any.
- `events/handlers/timeline.clj:625` `cue-domains` keeps the grid for normalizing and loop fitting (named in the as-built).
- `test/laser_show/events/handlers/grid_trigger_test.clj:241` "a timeline that follows MIDI timecode isn't started, so no pulse" puts a follower in the grid, which no file or edit can do now. `playback_test`'s `start-cue` row has the same rule for a show.
- `test/laser_show/vibes/engine_fuzz_test.clj:38`, `[4 1]`, is still a timeline in the grid.

Fix: delete the first and third; the others can wait for the next change there.

**N3. A cue whose `:tracks` isn't a list is refused with a poor message.** *Ran:* `:tracks 5` on a grid cue makes `check-cells!` throw `IllegalArgumentException`, "Don't know how to create ISeq from: java.lang.Long", with no `:member` or `:path`, because `timeline-cue?` calls `seq` on it. The docstring of `checked-project-files` promises ex-info with both. The file is still refused and the open show stays, so only the words are wrong, and only for a hand-edited file. Fix: in `check-cells!`, for `:cues`, refuse a `:tracks` that isn't `u/maps-or-nil?`, as `check-shows!` does, before asking `timeline-cue?`.

**N4. The two UI tests kept from 07 F3 can go too, if you want the 49 lines.** The ui lane kept `pick-queued-behind-a-reorder-…` and `modulate-queued-behind-a-reorder-…` because no other test would see a handler stop using the resolver. By reading, ordinary tests would: `field-base` in `modulator_handlers_test.clj:30`, `update-color-param-takes-a-plain-colour-test` and `update-keyframe-color-param-takes-a-plain-colour-test` name the effect by id and send no `:effect-path`, so a handler that read the place would find nothing and go red. What only the UI tests add is a handler that prefers a place when one is sent. Keeping them is fine.

**N5. The effect's id inside `slider-source-id` has no test** (07 F6; the ui lane says so). It is pure, and verify-6's two lines would hold it. Harm without it: the rest of a drag edits another effect, and Undo mends it.

## What I looked at hardest

### Late clock reports: light after Stop

Every way a late report could open a stopped transport still has an assertion at HEAD. `timing_handlers_test/chase-transition-requires-…` has the first three as rows.

| Way in | Held by |
|---|---|
| timecode entered, then Stop, then its On is read | "a Stop or Retrigger since", and the transport walk |
| timecode entered while Stop held a cue | "entered while Stop held cues", and `chase-reports-respect-explicit-stop-test` for the clock's half (`:allowed? false`) |
| something is held by the time it is read | "a cue held now" |
| an On that rebinds a held marker, as after a tempo edit | "a rebound marker keeps the focus and the transport" |
| an On for an episode a press stopped | `a-stopped-show-stays-stopped-…`, "a late On for k1 changes nothing" |
| an end from before Stop or a seek | `end-requires-a-current-run-…`, and `stop-fences-old-ends-…` end to end |

The fifth row mattered most: `one_at_a_time_test` o11 and the grid version of the press test both held it and both went. The show version still does. That test writes `:chase-stopped` by hand, and `shows_handlers_test`'s toggle table covers the press that writes it.

The rows dropped from both tables (04 F11) are reports with a field missing, which the clock never builds. The src checks behind them are unchanged, as D7 says.

No file of the safety stage or its tests is in the diff, and neither is `show_time.clj`. The src change to `press-cue` can only affect a grid cue that follows timecode, which can't exist now.

### The re-keyed walks

**Transport.** They still reach what they did, with one narrowing.
- A follower can still be pressed, stopped for its episode, re-armed, and delivered late, twice or never.
- `:quiet` presses a chased show twice. That lets go of it and clears `:chase-stopped`, which is what `:grid/release-key` left behind before, so the light case is reachable again. The as-built's numbers agree (22 of 43 seeds find the missing `:restart` check, 12 of 43 before).
- `openers` doesn't list `:shows/toggle-run`. That is right, and stricter: the show always follows timecode, so its toggle must never open the transport.
- Narrower: the two timecode windows no longer overlap, so two timecode shows are never chased at once. The app refuses such an overlap, and a timecode show beside a CDJ show is still walked. `followers-report-in-key-order-test` has three at once.

**Vibe.** `[3 1]` was a cue the pools must skip because it follows timecode; now they must skip it because it is empty. The rule it exercised is gone from `unplayable`, so nothing is lost.

### `check-cells!`

- **Shipped shows.** *Ran:* the default show and all eight example shows read through `read-show-resource`, with no timeline in any grid. Neither recorded show in `test-resources/` has one.
- **Can the app make a file it then refuses?** This would be the bad case, since Save reads its file back through the same check. I followed every writer of `[:chains :cue-chains]`: paste into a cell, cue files, example cues, dropped `.ild` and `.svg` files, `ensure-at`, and list pastes. The first two refuse a timeline, list pastes strip a copied item's timing, and the rest build cues without timing. List drops stay inside one list. I found no way in.
- An inferred timeline is refused too, and a test row has it. The message names the cell, and leaves it out for a cue placed nowhere.

### `drag_drop_cell.clj`

- Every drag in `src` starts through `dd/start-drag!`, which retires the scene's entry first. The entry is read only through `origin-drag`, which wants the very node that started it, in a showing window.
- So a source that goes away mid-drag leaves one held node until the scene's next drag, and no drop can read it. The namespace docstring says so now.
- The catch of a failed start stays, and `testfx_test/start-test-drag-…` covers both a refusal and a throw.
- `end-drag!` still ends only its own node's drag, and `done-retires-only-its-own-drag-test` has that.

## Cuts that lean on each other

Four covers that 07 names were cut by the domain lane. Each still has cover:

| 07 leans on | Cut by | What holds it now |
|---|---|---|
| F10: `retired-paint-cannot-end-or-edit-successor-test` | 04 F4 | `only-owned-undoable-changes-renew-the-deadline-test`: an older press's edit and end do nothing, for every gesture. `wrap-history` drops them before the step grid sees them |
| F4: `same-target-restart-…`, first half, and `old-document-capture-…` | 04 F3 | `a-capture-after-new-or-open-binds-nothing-test` for the show; the four tests verify-4 saw go red for the learn id |
| F2: `only-the-scan-in-progress-completes-test` | 04 F9 | the stale row of `scan-result-is-kept-test`. A stale *failure* has none, as the domain lane says |
| F3: `late-chain-writes-make-no-orphan-calibration-test` | 04 F5 | its fold, `late-chain-and-keyframe-writes-…` |

F3 also needs an edit of a deleted item to do nothing. The domain lane cut that from the pipeline block of `item-effects-find-their-item-test`, but "an item that is gone, another cue's or none: nothing" stays in the same test, for the list's change and the bank's add.

07 F9's cover, `stop-on-an-interrupted-thread-stops-and-keeps-the-interrupt-test`, went as well. D2 accepts that.

## Folds and the other src changes

- **`golden.edn`:** *Ran:* the timeline show's recorded digests are the same text, in the same order, on master and here. Only the keys changed.
- **`bad-numbers-read-as-missing-test`, `write-project-says-why-test`, `chain-without-errors-is-unchanged-test`:** every old row that mattered is there. The Decimate row has 100 points against a budget of 16, so it does drop points.
- **`capture-step`:** New and Open keep `:next-seq`, and `show-clock/start!` resets the runtime, so a log can't go back under a running clock.
- **`playable-shows`, `reconcile-chase-sources`:** they read shows only, and agree with each other and with the two docs in `domains.clj`.
- **`kept-effect-cells`:** `restore-fx` and the handler both take the set.
- **`load-strict`:** a member named twice falls to the size and CRC checks, as the lane ran by hand.
