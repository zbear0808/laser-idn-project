# Verify 5: 05 (state, timeline) and 06 (render)

Checked: 05 F2-F6, F8-F10 and 06 R1-R4, R6-R8, code at `5ee1aba6`. **Nothing is refuted. Three parts are milder. The rest is confirmed**, some of it with a condition or a correction below.

*Ran* means a mutation in a scratch copy (`/tmp/rfr-v5/tree`): one src change, then the namespaces said to cover it, all in one JVM, with walks at their default seeds. *Read* means code, greps and `git log`.

## 1. Table

"Lines" are the area's own counts for tests, net of any row I ask to keep. Light, saved: does the finding touch light, or saved files. No origin commit I looked up carries a `Safety-reviewed` trailer.

| Finding | Test vars | Area | Mine | Test lines | Src lines | Light | Saved files |
|---|---|---|---|---|---|---|---|
| F2 | `a-late-input-never-goes-to-a-pass-…`, `a-late-input-before-a-jump-…`, `a-press-just-before-a-seek-…`, `entries-before-the-first-tick-…`, `a-seek-before-the-run-starts-…` | fold | **confirmed**, all 5 (*Ran*) | 77 | 0 | no | no |
| F3 | `pass-boundaries-test` :694-722 | shrink | **confirmed** (*Ran*) | 29 | 0 | no | no |
| F4 | `a-read-back-that-differs-refuses-test` | fold | **confirmed** (*Ran*) | 18 | 0 | no | yes |
| F4 | `rejected-save-preserves-existing-archive-test` :910-921 | shrink | **confirmed** (*Ran*) | 12 | 0 | no | yes |
| F4 | `a-save-is-forced-to-disk-…`, second branch | shrink | **milder: fold** it into says-why (*Ran*) | 2 | 0 | no | yes |
| F5 | `a-stamp-that-isnt-finite-…`, `a-start-that-isnt-finite-…` | cut both | **confirmed** (*Ran*, callers *Read*) | 25 | 2 expressions | no | no |
| F6 | `capture-step-starts-fresh-when-the-log-went-back-test` | cut both | **confirmed** (*Ran*) | 10 | 1 | no | no |
| F6 | `capture-step-clamps-a-restart-ticks-stamps-test` | cut both | **milder: cut test**, keep the clamp (*Ran*) | 10 | 0, not 2 | no | no |
| F6 | `capture-mark-is-what-the-take-holds-test` | fold | **confirmed** (*Ran*) | 7 | 0 | no | no |
| F8 | `an-entry-kind-neither-knows-…`, `a-result-after-new-or-open-…` | cut test | **confirmed** (*Read*) | 26 | 0 | no | no |
| F9 | `set-aside-keeps-the-newest-five-test` :187-190, `unreadable-file-is-kept-aside-…` :81-84 | shrink, with src | **confirmed** (*Ran*) | 7 | 10 | no | yes |
| F10 | `zero-delay-submit-…` :322-329, `take-review-fixes-test` :479-486, `strict-zip-…` :154-156, the two `xml_test` number tests | shrink, fold | **confirmed**, all (*Ran* for the first and third, *Read* for the others) | 38 | 3 | no | yes |
| R1 | `clear-paste-and-move-…`, `a-press-stops-a-chased-cue-…`, `show-follower-takes-over-…`, `show-key-chases-mtc-test` | cut both, 3 folds | **confirmed** (*Read*; the handler guards *Ran*) | 150 | 12 | no | only if `check-cells!` changes |
| R2 | `stale-chase-off-…`, `stop-outlasts-…` | cut test | **confirmed** (*Ran*) | 89 | 0 | yes | no |
| R2 | `seek-fences-…`, `retrigger-fences-…` :472-496, `report-for-an-old-run-…` | fold | **confirmed** (*Ran*) | 72 | 0 | yes | no |
| R2 | `chase-reports-respect-explicit-stop-test`, example 5 | shrink | **milder: keep one 8-line case** (*Ran*) | 30, not 38 | 0 | **yes** | no |
| R2 | `new-show-rejects-old-chase-reports-test`, held reports | shrink | **confirmed** (*Ran*) | 9 | 0 | yes | no |
| R3 | `decimate-through-the-one-by-one-fallback-test`, `infinite-colours-…` | fold | **confirmed**, with a condition (*Read*) | 42 | 0 | no | no |
| R4 | `a-pulse-goes-with-its-own-source-test`, `a-hold-is-timed-…` | cut test | **confirmed** (*Ran*) | 44 | 0 | no | no |
| R6 | `a-start-forgets-the-runs-that-failed-test` | cut both | **confirmed** (*Ran*) | 8 | 8 | no | no |
| R7 | branches in 6 tests | shrink | **confirmed**, all 6 (*Ran* for 4, *Read* for the preset memo and `a-press-that-played-nothing-…`) | 55 | 0 | no | no |
| R8 | `a-wall-clock-step-…`, `chain-cache-hit-that-throws-…`, `cue-warnings-round-…` | cut test | **confirmed**, all 3 (*Ran* for the first, *Read* for the others) | 37 | 0 | no | no |

## 2. R2, the light case

**The mutation the report asked for:** with the `:restart` check gone from `install-chase`, the transport walk goes red at two of its three default seeds (20261201 and 4242), with "a chase On … opened the transport for an episode from before the last Stop or Retrigger". The table `chase-transition-requires-…` goes red too ("a Stop or Retrigger since"). `chase-reports-respect-explicit-stop-test` stays **green**: it never guarded that check.

**What the shrink would lose.** An On also carries `:allowed?`: was the transport free when timecode entered? The clock sets it (`show_time.clj`, `free-to-start?` in `chase`). With it always true, one thing goes red across the show-time, timing-handler, transport-walk and show-clock tests: line 1132, inside example 5. The handler table only checks what the handler does with a given `:allowed?`, and the walk is green at its default seeds. Without it, a late On could light the stage after a Stop, once the held cue is gone. That is still rare, but it is light and nothing else covers it, so the skill's table says fold.

This replacement is enough. I ran it: green on the shipped code, red with `:allowed?` always true, and red with the restart id dropped.

```clojure
(init! {B circle} {cs follower})
(handle! {:event/type :grid/trigger-cell :col 1 :row 0})
(handle! {:event/type :transport/stop})
(let [{rt :runtime ons :reports} (step (:runtime start) 70.0 (mtc-at 70))]
  (is (= [(on-report CS 0 :none (chase-id rt CS) {:restart (restart-id) :allowed? false})] ons)))
```

**A correction to the coverage claim.** The report says the walk asserts that an old report changes nothing. It does, but at its default seeds it stays green with any one of these guards removed. The tables are what hold them:

| Guard removed | Handler table | Walk, default seeds |
|---|---|---|
| `:restart` in `install-chase` | red | **red** |
| `:allowed?` in `install-chase` | red | green |
| nothing held now, in `install-chase` | red | green |
| the owner | red ("another owner there now", "an Off for another marker") | green |
| the source version | red | green |
| the clock's episode, for an On and for an Off | red | green |
| `position-ids` of an end | red ("restarted since", "seeked since") | green |
| the run of an end | red | green |
| the document | red ("another show") | green |

So the cuts stand, on the two tables in `timing_handlers_test`. **Those two tables must stay.** The other half, that the clock names the right seek and restart in its report, is covered by the walk: with either left out, all three seeds go red ("the end of …'s current run left it playing").

## 3. The other two milder ones

**F4, a disk that can't be forced.** The report calls it the same throw as a full disk. It isn't: the full-disk case replaces the whole of `save-to-zip!`, so it never reaches `force-to-disk!`. With a failed force swallowed inside `save-to-zip!`, only this branch goes red, and the app would report a save the disk refused. That is loss with one rare condition, so fold: one more case in `write-project-says-why-test`, about 4 lines, and the 6 go.

**F6, the restart clamp.** The report puts the harm at "a few hundredths of a beat below 0". But Capture floors the phrase's start to its bar, so a stamp just under 0 falls in bar −1. I ran a HIT dated 10 ms before a reset to beat 0, then a HIT four beats on:

| | Presses in the take | Take's end |
|---|---|---|
| clamped, as shipped | 0.0, 4.0 | 47.12 |
| clamp removed | 3.98, 8.0 | 51.12 |

The whole phrase lands a bar late. It is still rare (a press and a Stop or Retrigger in one tick, the press dated before the tick before) and Undo mends it, so the test can go. The guard is one argument and spares a whole bar's shift: keep it.

## 4. Confirmed, with a condition or a correction

- **F2.** The proposed rows are right: I evaluated them and got `{:beat 8.0 :pass 2}`, `{:beat 8.0 :pass 1}`, a beat just under a closed pass's end, and an open at 22.0. The rows catch `stamp` ignoring the floor. They don't catch `stamp-new` no longer moving `:pass-floor`, and neither do the walk's default seeds. **Seed 34 does** (invariant 3), and it is one of the nightly's 1 to 200, so after the cut that fault shows up at night, not on a push. The same goes for `:nil-stamps`: with `open-pass` dropping them, every test here stays green, `entries-before-the-first-tick-…` included, and only seed 34 goes red. That test doesn't guard what it is credited with.
- **F3.** With the brace's end ignored at a Stop, `a-stop-closes-the-open-pass-test` goes red for both the loop and Punch.
- **F4, the fold.** With the read-back check removed, says-why goes red. Only the NaN row catches a comparison that reads NaN as 0.0, which needs a serializer that turns NaN into 0.0: fine to drop. The "no temporary file left" check needn't move, since `rejected-save-…`'s other cases go red without the clean-up.
- **F5.** Unreachable holds. A chased beat has to pass `inside?`, which is false for NaN. `playback/seek-beat` is not a finite check, whatever the report says (`max` and `min` pass NaN through), but its beats come from the ruler, the cursor and the seek slider, not from a file or a device. With both src changes made, only the two cut tests go red.
- **F6, the log that went back.** With the check removed, only its own test goes red. The door it backs up has its own test: `capture-after-new-test` goes red if New forgets `:next-seq`.
- **F9.** With one name each, `Files/move` refuses to overwrite: a declined copy stays and is offered again. An unreadable rig stays at `rig.edn` until the next rig write replaces it, so there the older broken file is safe and the newer one is not. That needs two launches in one second. The wrong-shape check that stays needs a `:now` of its own.
- **F10, the zip that names a member twice.** Stronger than reported: with the check removed, the test is still **green**. The size and CRC checks refuse such a zip already, naming the same member. The check only changes the message.
- **F10, the zero-delay submit.** The block that stays goes red when the write runs before the rig is kept.
- **R1.** I searched for every way a timeline gets into `:cue-chains` and found only the project file, as the report says. Paste, cue files and dropped files all refuse or can't hold one, `set-chase` takes a show id, and no show or example in `resources/` has one. Making `check-cells!` refuse it touches the reader of saved files, so it belongs in that decision. `a-stopped-show-stays-stopped-…` writes `:chase-stopped` by hand; the press itself is covered for shows in `shows_handlers_test` (:207-225).
- **R3.** The fold needs a bigger frame. `chain-without-errors-is-unchanged-test` runs 5 points, and Decimate's smallest budget in these tests is 8, so adding Decimate to that chain tests nothing. Give the row its own lit circle. I counted 4 lines for it.
- **R4.** There is a likelier way in than an edit: a vibe change to one whose HIT is effects only, between the two presses. It still needs two sources on one role and then one of them going away. `a-pulse-goes-with-its-hold-test` and `a-pulse-stays-for-its-own-press-test` go red for each half of `pulse-goes?`, and the pad's hold in `release-unbound` is held by `a-key-that-loses-its-role-lets-go-test`.
- **R7, the FX set.** The report credits `check-vibe-edit` in the vibe walk. The walk stays green with those rules broken. `flash-and-fx-set-share-an-effect-cell-test` goes red for all three, so the cut stands, on that test.
- **R7, the rest.** The malformed follower's kept branch throws through the same catch; the lost status is `status-is-sent-only-when-it-changes-test`'s; a watchdog report with no pulse goes red in the vibe walk.
- **R8, the wall clock.** Timing by the wall clock instead goes red in the vibe walk and two watchdog tests, and by either clock in `stuck-hold-is-released-test`. Only "due when both clocks say so" is left uncovered, which nobody would write by accident.

## 5. Totals that survive

| | Test lines | Src lines |
|---|---|---|
| 05, F2-F6 and F8-F10 | about 261 | about 16 |
| 06, R1-R4 and R6-R8 | about 536 | about 20 |
| **Both** | **about 797** | **about 36** |

The three milder verdicts take back about 12 test lines and 2 src lines. R3's row takes back 4 more.

**Touching light:** R2, about 200 lines, all tests, no guard. **Touching saved files:** F4 (32), F9 (7, and 10 in src), F10's rig and zip parts (15, and 3 in src), and `check-cells!` if R1 closes that hole.

## 6. How the runs went

- **I ran the whole unit suite once by mistake**, at 20:43, in my scratch copy: `-e` after the `:test` alias goes to the test runner, not to Clojure. It included the allocation scorecard and overlapped other checkers' runs. Nothing here rests on it. Its one failure was a pacing test on a loaded machine.
- **The coordinator's `pkill` at 21:15 hit my JVM, pid 90501, and I lost nothing.** All its mutations had printed by 20:56; it was hanging at exit. The next script failed on a syntax error of mine at 21:16. I fixed it and ran it again, and every later run printed its last line.
- `default-rig-file-test` is red in all my state runs, the baseline included: my JVM lacked the runner's temp rig folder. It says nothing about the mutations.
- I ran single walk seeds the reports cite (4, 34, 57, 65, 82, 85, 106, 127), and no sweep.
