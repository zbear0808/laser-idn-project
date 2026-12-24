# 06 render: services/, animation/, routing/, vibes/

Code read at `5ee1aba6`'s tree. *Read* only: no test, sweep or app was run. (`clj -M:callgraph callers` failed for me with a missing file, so callers are by grep; each proof says what was searched.) Seconds are the slowest OS in `test-results/ci-times`. Paths are under `test/laser_show/` or `src/laser_show/`.

## 1. Summary

1,138 deftests in the area (fuzz, golden and pin files included). I listed every name and opened roughly 370 (an estimate), among them every row scoring 3 or more except `calculate-selection-test` (§ 4).

| Verdict | Tests | Test lines that go | Seconds | Src lines that go |
|---|---|---|---|---|
| cut both | 2 | 63 | 0.02 | about 20 |
| cut test | 9 | 209 | 1.57 | 0 |
| fold | 8 | 213 | 0.10 | 0 |
| shrink | 8 | 102 | 0.02 | 0 |
| **all** | **27** | **about 587** | **about 1.7** | **about 20** |

The area is mostly sound. The finds sit in one place: the late reports between the show clock and the event agent (`show_time_test.clj`), which a handler table and a seeded walk now cover, and which were written before the walk was. Everything else is small. Most of the per-tick `try`/`catch` guards are right: one bad cue would otherwise darken all of them 60 times a second.

## 2. Findings that change something

### R1. A grid cue that follows timecode: unreachable since the grid lost timelines — cut both, and fold the grid/show pairs (150 test lines, about 12 src lines)

**Condition:** a cue in `[:chains :cue-chains]` that is a timeline with `:timeline/chase`. **Unreachable** in the app. Commit `86f5e0d8` (2026-11-25, "the grid loses timelines"); `state/clipboard.clj` `timeline-clip?` says "The grid never holds one". Searched every way in:
- paste: `events/handlers/grid.clj:113` refuses it with a notice; `clipboard/payload` never gives one and strips `:timeline/start`, `:timeline/duration`, `:track-id` from pasted items;
- a cue file: `state/cell_file.clj:102` refuses it; saving one is refused at `events/handlers/grid.clj:130`;
- `:set-chase` and `:set-tc-start` ops: `:timeline/apply-op` takes a `:show-id`.
- **The one hole:** `state/persistent.clj` `check-cells!` accepts a timeline in `:cue-chains`, so a hand-edited or pre-November project file still gets one in. Old files don't count (AGENTS.md § No Users Yet).

**Harm if a file had one:** it would play by hand and not follow timecode. Minor. Better: `check-cells!` refuses it, as `check-shows!` refuses a show that isn't a timeline.

| Test | Lines | Secs | Verdict |
|---|---|---|---|
| `animation.show-time-test/clear-paste-and-move-prune-chase-test` (:989) | 55 | 0.02 | cut: every step is a grid follower cleared, pasted over or moved |
| `…/a-press-stops-a-chased-cue-until-timecode-enters-again-test` (:1196) | 66, about 46 go | 0.05 | fold into `a-stopped-show-stays-stopped-until-timecode-enters-again-test` (:1389), the same steps for a show. Move over its two own branches: pressed again it follows from the next tick; New and Open let go |
| `…/show-follower-takes-over-its-manual-run-test` (:1331) | 29 | 0.01 | fold: `chase-takes-over-a-playing-cue-test` (:813) was re-keyed to shows in `03a0ff52` and is now the same test |
| `…/show-key-chases-mtc-test` (:1310) | 20 | 0.01 | fold into `chase-activates-and-reports-test` (:617) once that uses a show key |

**Src that goes:** the `:cue-chains` half of `timeline/shows.clj` `playable-shows` (4 lines, which also walks every cue in the grid on **every tick**); the `chases?` test in `timeline/playback.clj` `press-cue`; `:timecode` in `vibes/library.clj` `unplayable` with its words in the views; the timeline notice in `events/handlers/grid.clj` `save-cue`. `events/handlers/timeline.clj` `cue-domains` can keep to `:shows` for `followers` and `reconcile-chase-sources`. **Stays:** `h/toggle-chase` (it also stops a plain playing cue, and shows use it).

**Who else uses it (work, not a blocker):** tests that use a grid follower for convenience need a show key: `chasing-timeline-follows-mtc-test`, `mixed-keys-report-in-key-order-test`, `new-show-rejects-old-chase-reports-test`, `timing_handlers_test` (:164, :276), the walks' `[2 0]` (`transport_walk_test`) and `[3 1]` (`engine_fuzz_test`), `vibes/library_test` (:19), `subs/vibes_test` (:586, :807). Outside my area, `events/one_at_a_time_test` o11 and o11b (:279, :293, about 32 lines) become cuts too.

**Confidence:** high that it can't be reached without a crafted file; medium on the src lines, which I counted by reading. **Refuted by:** a plan to bring timelines back to the grid.

### R2. A clock report still in flight while the user acts — cut or fold 5 tests, shrink 2 (about 208 lines, 0.04 s)

**Mechanism:** the clock sends `:show-clock/cue-ended` or `:show-clock/chase` to the event agent. The user's Stop, seek or Follow-off is handled first, so the report arrives late and must change nothing.
**Conditions:** a run ends, or timecode enters or leaves (ordinary, a few times a show) + the user's action lands in the milliseconds before that report is handled (**rare**). The longer tests need three or four actions in that same gap.
**Harm:** mostly minor (a show stops, or a seek is lost; press again). **Light** in one case: a late chase On after Stop reopens the transport.
**Origin:** `b699583d`, `6bfb56e3` (reactivity plans 03 and 15), found by reading.
**Covered by:**
- `events.timing-handlers-test/end-requires-a-current-run-and-position-test` and `chase-transition-requires-show-version-owner-and-clock-test`: tables of every guard, including "seeked since", "restarted since", "another run", "another owner", "another version", "a Stop or Retrigger since";
- `timeline.transport-walk-test`: 1,500 steps a seed, reports delivered late, twice or never; asserts that an old report changes nothing and that only a fresh episode opens a closed transport. Written `13c0cf50` (2026-12-01), **after** these tests.

| Test in `animation/show_time_test.clj` | Lines | Verdict |
|---|---|---|
| `stale-chase-off-cannot-retire-a-restart-test` (:1045) | 61 | cut test. Follow off, Stop, Play and Follow on again, all before one report lands. "A missing owner" is a report no caller builds. The 250 ms retry is in `due-reports-keeps-separate-memories-test` |
| `stop-outlasts-an-old-end-and-a-chase-cleanup-test` (:1167) | 28 | cut test. An old end **and** an old chase Off **and** a newer run, both redelivered |
| `seek-fences-an-end-on-the-same-run-test` (:389) | 37 | fold into the table's "seeked since" row |
| `retrigger-fences-an-end-on-the-same-run-test` (:472) | 25 of the test | fold its first part (:472-496). **Keep** the second (:497 on): Retrigger, then Open, then a show playing to its end is an ordinary night |
| `report-for-an-old-run-changes-nothing-test` (:306) | 10 | fold into the table's "another run" row |
| `chase-reports-respect-explicit-stop-test` (:1107) | 38 of 59 | shrink: drop "example 5" (:1108-1145), an On held across Stop, then a tempo edit, then a doubled Off. Keep "the last cue" (:1146 on), which is Stop with a chased show, then Play |
| `services.show-clock-test/new-show-rejects-old-chase-reports-test` (:1247) | about 9 of 98 | shrink: drop `unchanged-by?` and the held reports (:1267-1272, :1286, :1292, :1305). Keep New and Open while timecode runs. The table has "another show" |

`stop-fences-old-ends-and-holds-survivors-test` (:355) **stays** as the end-to-end representative: Stop is the light case.
**Guards stay** (`position-ids`, `source-version`, `intent-owner`): a few lines each, and the walk asserts them.
**Confidence:** high for the folds and `stop-outlasts`; medium for `chase-reports-respect-explicit-stop`, because of the light. **Settled by:** a scratch run of the walk with the `:restart` check removed from `install-chase`; it should fail within the default seeds.

### R3. The one-by-one fallback met by Decimate — fold (46 lines, 0.03 s)

- `animation.effects.points-test/decimate-through-the-one-by-one-fallback-test` (:140, 24 lines) with its helpers `failing-effects`, `failing` and `chain-through-the-fallback` (:126-139, 14 lines, used only here).
  Conditions: an effect throws part way through a frame (uncommon; the only built-in case I saw is `##Inf` colours) + Decimate in the same chain (ordinary) + the failing one before, then after it. Harm: minor, one effect skipped.
  Covered by `effects-kernel-test/a-throw-on-a-frame-reruns-one-by-one-from-the-input-test`, `effects-test/failing-effect-skips-only-itself-test` and `chain-without-errors-is-unchanged-test`. The one thing it adds, that a point-dropping effect restarts from the whole frame, is one more effect in the last one's chain.
- `animation.effects-pin-test/infinite-colours-fail-as-they-did-test` (:159, 8 lines): the same fallback for three effects, a pin of an old refactor (`7ec652f1`). `a-throw-on-a-frame-…` uses the same `##Inf` frame through hue-shift.

**Origin:** `e7b93e40`, with the feature; not seen. **Confidence:** medium. **Refuted by:** a frame-op that keeps state between the two passes.

### R4. Two sources holding one vibe role after its pool emptied — cut test (44 lines, 0.02 s)

- `vibes.engine-test/a-pulse-goes-with-its-own-source-test` (:594, 25 lines)
- `vibes.watchdog-test/a-hold-is-timed-whoever-pressed-its-role-last-test` (:157, 19 lines)

**Conditions:** a pad holds HIT and a key presses HIT too (uncommon) + the pool became empty between the two presses (rare: an edit while a key is down) + the key's binding is then removed while the pad still holds (uncommon).
**Harm:** minor: a pulse stays up, or goes early, until the next press.
**Origin:** `9492b99d`, `ace6da39`, "review of lane C", by reading.
**Covered by:** `engine_fuzz_test.clj` `a-pulse-goes-with-its-hold-test` and `a-pulse-stays-for-its-own-press-test` (:923, :928), which stage the very same state in both directions, and the walk's `check-pulses`. `release-all-lets-go-of-some-roles-test` has the `:roles` path that `release-unbound` takes.
**Guard stays:** `pulse-goes?` is four lines and the walk asserts it. **Confidence:** high.

### R5. The show clock's stop, at Quit — cut test (39 lines, 1.54 s)

- `services.show-clock-test/stop-on-an-interrupted-thread-still-stops-test` (:137, 15 lines, 0.53 s). **Unreachable:** `show-clock/stop!` is called only by `app/stop!` (and dev tools), and no `.interrupt` in `src/` targets that thread (all of them re-set the caller's own flag, or interrupt the gamepad's). `ui-test.app-lifecycle-test/stop-on-an-interrupted-thread-still-lets-go-of-the-rig-test` (:606) runs the whole `app/stop!` interrupted.
- `…/stop-warns-of-a-tick-that-outlasts-its-wait-test` (:153, 21 lines, 1.00 s). A tick over 1 s (rare) + Quit (once a night). Harm: minor, a log line. With both gone, the helper `input-clock-thread` (3 lines) goes.

**Origin:** `ae0b8223`, red tests written from reading. **Guards stay:** `worker/join-fully` is one shared call, the `if` two lines. **Confidence:** high.

### R6. `forget-run-errors!` — cut both (8 test lines, 8 src lines)

`services.show-clock-test/a-start-forgets-the-runs-that-failed-test` (:577, 8 lines, 0.00 s).
**Conditions:** a show's run is failing when the clock stops (uncommon) + the clock starts again in the same process (**unreachable** for a user: `show-clock/start!` is called once, in `app/start!`; the others are `dev/` and tests).
**Harm:** minor: an old error key stays, in a dev REPL, until the process ends. **Origin:** `b28d8008`, an integrator's review.
**Src:** `services/show_clock.clj` `forget-run-errors!` (6 lines), its call in `start!`, and the words in `start!`'s docstring. `output-errors/forget!` stays (the streaming engine uses it).
**Confidence:** high. **Refuted by:** a plan to stop and restart the clock without quitting.

### R7. Branches of likely tests that need a second fault — shrink (55 lines)

| Test | Goes | Why |
|---|---|---|
| `animation.show-time-test/a-malformed-follower-stops-only-itself-test` (:1601) | 24 lines: :1640-1649, :1661-1666, :1667-1674 | The throw is staged by redefining `playback/djlink-beat`: every number the chase reads is now read safely (`model/anchor-ms`, `tc/tc-start`, `shows/length-beats`), so nothing known throws there. Keep one branch (:1624-1639) for the catch in `chase-each`: without it an unknown throw stops every tick. Gone: the "documented, not fixed" one, the one beside a second show, and two faults in one tick |
| `vibes.engine-test/fx-set-edits-switch-the-playing-vibe-test` (:659) | 12 lines: :678-689 | FLASH held (ordinary) + two edits of the FX set by mouse in that hold (uncommon). Minor: an effect cell on or off until the next press. `check-vibe-edit` in the vibe walk covers it |
| `services.show-clock-test/opening-a-show-while-following-midi-clock-gets-the-clocks-tempo-test` (:856) | 8 lines: :882-887, `lost?` | Open while following a clock is ordinary; status events lost for a whole second as well isn't. `status-is-sent-only-when-it-changes-test` has the retry |
| `services.frame-service-test/preset-memo-returns-the-same-frame-until-params-change-test` (:391) | 6 lines: :427-432 | A generator that throws leaves the memo alone because `make` runs before `put`: nothing to guard |
| `vibes.watchdog-test/released-once-test` (:91), `a-press-that-played-nothing-is-a-hold-too-test` (:115) | 5 lines: :101-102, :130-132 | A watchdog report without `:pulse` is one from an older build; `watchdog/due` always names it. The second repeats the late report |

**Confidence:** high, but medium for the FX set.

### R8. Single cuts (37 lines)

- `vibes.watchdog-test/a-wall-clock-step-neither-hides-nor-hastens-a-stuck-key-test` (:134, 22 lines, 0.00 s) — **cut test**. A key stuck for 60 s (uncommon) + the wall clock stepping by minutes in that minute (uncommon). Harm: minor, let go late or early. The design rules it out (ages come from the pulse view), and `show-clock-test/watchdog-event-is-sent-once-per-interval-test` presses with a wall time 61 s old and expects nothing at 500 ms of show time. `7722b1ec`, by reading. Move its last line (VIBE keeps the wall clock) if wanted; `stuck-hold-is-released-test` has VIBE at 61 s. Confidence medium: the "hides" direction would then rest on the design alone.
- `services.chain-cache-test/chain-cache-hit-that-throws-is-caught-as-a-run-is-test` (:211, 9 lines) — **cut test**. `effects/replay-reports!` throwing is **unreachable** as far as I can read: it only looks up instances that already ran clean. The catch stays: it serves the chain's own run. `e9bc2ef4`, by review.
- `services.show-clock-test/cue-warnings-round-only-finite-numbers-test` (:775, 6 lines) — **cut test**. A NaN fps is **unreachable**: `compose/cue-warnings` divides a scan rate clamped to 1,000-100,000 by a count it has checked is positive. `fit-guard-test/whole-and-tens-read-only-finite-numbers-test` tests the rounding itself. `63a81d2d`.

## 3. Keeps scoring 5 or more, and close calls

No keep scores 5 or more: the three such rows are R5 (two) and R3.

- `show-clock-test/slow-event-cannot-move-a-cue-back-test` (4.0, 0.51 s): a slow event is ordinary, and it was a real fault once (c5). Positions have since left app state, so only a redesign could fail it. For `test-pyramid`, not here.
- `show-clock-test/clock-survives-an-error-test`, `failing-cue-renders-empty-test`, `a-throwing-resolver-keeps-the-last-routing-test`: one fault each, and without the guard every laser goes dark.
- `show-clock-test/a-failing-live-edit-is-reported-once-and-dropped-test`: one fault, on every tick of a drag.
- `show-clock-test/blackout-latch-release-test`, `a-gap-while-streaming-turns-estop-on-test`: light. A sleeping laptop is ordinary.
- `show-clock-test/status-is-sent-only-when-it-changes-test`: its "write was lost" step is a busy event agent, which happens.
- `show-time-test/follow-off-and-replace-prune-chase-test`: ordinary edits, undo and redo. Two late-report asserts in it could go with R2.
- `show-time-test/a-malformed-cue-stops-only-itself-test`: a length saved as text really throws; one condition.
- `chain-cache-test` "a run that throws is never kept": would clear a live error report.
- `offline-render-test/ilda-export-leaves-the-live-error-status-alone-test`: exporting while a laser fails is one uncommon condition.
- `effects-kernel-test/a-point-kernel-factory-must-return-a-kernel-test`, `a-kernel-changes-only-what-it-declares-test`: the effect registry's contract, the second also what lets a run skip channels.
- `engine-test/edits-after-an-undo-converge-test`: Add vibe, Undo, Add vibe is ordinary.
- `engine-test/stale-voices-are-forgotten-test`, `never-stops-someone-elses-cue-test`, `hit-during-a-solo-flash-waits-for-its-release-test`, `flash-and-fx-set-share-an-effect-cell-test`: overlapping keys and grid clicks are how vibe mode is played.
- `refs-test/a-replaced-cell-goes-back-to-its-owner-while-it-is-there-test`: its flash and held-key branches need a move **and** an Undo inside one hold (rare), and would free about 15 lines of `give-back` and `fx-owners`. Kept: letting go of a held Blackout or dimmer in an Undo makes more light. Worth the owner's look if vibe refs are ever simplified.
- `rig-test/routing-scan-rate-keeps-to-the-drivers-range-test`: its odd ranges need a bad add-on, one uncommon condition.
- `rig-test/match-discovered-test`: two devices with one unit id is one uncommon condition, and mixing up two lasers is worse than minor.
- `ilda-store-test/racing-decodes-keep-one-test`: the clock and the screen both decode, many times a second.
- Bad saved values (`target_steps_test`, `targets_test`, `frame_service_test` :785, :1158, :1274, `offline_render_test` :58, `effects_test` :653): single conditions, kept by the rules. Offline render's huge steps (6 lines) and `frame_service_test`'s loop that doesn't play (9) repeat reader tests and could fold.

## 4. Where the script misled

**High but plain keeps:** the `with-redefs` signal scores counting and timecode stubs as if they staged a fault: `chase-activates-and-reports` (3.5), `chain-run-says-how-it-ran` (4.0), `ilda-export-writes-each-frame-…` (4.0), `a-clips-seconds-after-a-pause-…` (4.0; pause, seek and loop are ordinary), `calculate-selection` (3.0). The words "after", "again", "then" and "while" score almost every playback test, since playback is a sequence. I did not open the body of `calculate-selection-test`; its name and row show plain selection rules.

**Finds under 3 or not listed:** `clear-paste-and-move` and the show/grid pairs (R1), `seek-fences`, `retrigger-fences`, `report-for-an-old-run` (R2), `a-hold-is-timed` and `a-pulse-goes` (2.0), `cue-warnings-round` (2.0), `a-start-forgets` (none), `infinite-colours` (none).

**Signals that would help:**
1. The words "old", "fences", "outlasts", "cannot retire", "whoever", "held … delivered": a report or a hold crossing another action.
2. A test that dispatches an internal event by hand (`:show-clock/*`, `:reason :watchdog`), or feeds the same reports twice: +2.
3. A test in a namespace whose mechanism has a `*_walk_test` or `*_fuzz_test` **newer** than the test: a fold candidate.
4. A redefinition whose body only counts, or is `constantly`: 0, not 1.
