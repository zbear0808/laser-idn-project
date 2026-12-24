# 05: state, rekordbox, timeline

Code at `5ee1aba6`. Everything here is *Read* (code, tests, `git log`, greps); no test was run. Seconds are the slowest OS in CI.

## 1. Summary

The area has 652 tests. I read every deftest name and opened about 330, including all 35 listed rows. Most of it is ordinary: pure tables, round trips, bad saved values, and saves that fail. The rare cases are in two places: the rig writer's hand-over of a waiting Exit, and recording's inputs that fall inside one 16 ms tick.

| Verdict | Tests | Test lines saved | Seconds | src lines |
|---|---|---|---|---|
| cut both | 6 | 116, plus 56 in two `events/` tests | 0.04, plus 0.28 | about 25 |
| cut test | 2 | 26 | < 0.01 | 0 |
| fold | 8 go | about 117 net | 0.05 | 0 |
| shrink | 8 stay, smaller | 77 | not measured by branch | about 13 |
| keep | the rest | | | |

About **336 test lines here, 56 in `events/` and 38 in src**. Time saved is negligible: the gain is reading and upkeep.

Files are under `test/laser_show/` and `src/laser_show/`.

## 2. Findings that change something

### F1. A waiting Exit carried from one rig write to the next: **cut both**
- `state/rig_store_test.clj:244` `superseding-rig-carries-the-waiting-then-test`, 56 lines, 0.02 s.
- Goes with it, in the events area: `events/menu_system_handlers_test.clj:106` `try-again-superseded-by-an-autosave-still-quits-test` (26 lines, 0.26 s) and `events/core_test.clj:492` `a-retired-app-s-try-again-never-quits-the-next-app-test` (30 lines, 0.02 s).
- **Conditions:** a rig write failed and Exit asked about it (uncommon) + the writer is busy with another write when Try again is clicked (rare: that write is due at once, so it waits only behind one running) + a rig edit lands before the writer is free (rare). The core test adds a second app in the same JVM (dev only).
- **Harm:** minor. The newer rig is still written; the user presses Exit again.
- **Origin:** `3f48651f`, a review follow-up ("B9"), found by reading.
- **Also covered:** a superseded rig is never written or reported (`writer-keeps-only-the-newest-test`); Exit waiting for a write in flight (`exit-waits-for-a-rig-write-in-flight-test`). Both stay.
- **src, about 18 lines:** `carried-then` and the `:instance` wrapping in `events/core.clj` `effect-rig-write` (its callback closes over `then` again, as before `3f48651f`); `submit!`'s 5-arity, the take-over in its `swap!`, and `:then` in `write-pending!` in `state/rig_store.clj`. `effect-rig-write` is the only src caller that passes a `then`.
- **Confidence:** high. Refuted by a common way for a rig write to take seconds.

### F2. Recording inputs inside one tick: **fold** into the pure tables
All in `timeline/recording_test.clj`. Each drives the whole pipeline to stage one instant that `stamp-examples-test` (line 276) or `recording-boundary-test` can state in one row. The guards stay. `recording-walk-test` generates presses 0 to 20 ms or 300 ms late, seeks and loops; `nightly.yml` sweeps it at 200 seeds.

| Test | Lines | Conditions | Becomes |
|---|---|---|---|
| `:1107 a-late-input-never-goes-to-a-pass-before-one-logged-ahead-of-it-test` | 41 | two sources press the same key within a tick or so (rare) + the later one is dated 120 to 300 ms back, over a pass boundary (rare) | two `stamp` rows with `:pass-floor`: 2 after a wrap gives `{:beat 8.0 :pass 2}`; 1 before the first pass gives `{:beat 8.0 :pass 1}` |
| `:1019 a-late-input-before-a-jump-…` | 16 | a seek (ordinary) + a press handled 100 ms late across it (rare) | nothing: the same closing-pass rule as the wrap test, which stays |
| `:1072 a-press-just-before-a-seek-…` | 8 | a press and a seek inside one tick (rare) | one `stamp` row: a beat past a closed pass's end reads just under it |
| `:972 entries-before-the-first-tick-…` | 10 | a press within 16 ms of Record (rare) | nothing: the walk; `:nil-stamps` also serves the count-in |
| `:983 a-seek-before-the-run-starts-…` | 10 | a seek within 16 ms of Record (rare) | one row in `the-first-pass-opens-test`: `:punch-in 8.0`, `:pos 22.0` opens at 22.0 |

- **Harm:** minor: one press at the wrong beat, in the wrong pass or missing from a take that can be undone.
- **Origin:** `fa808557`, `0267e9ae`, `ee99e0fd`, `f3b244b9`. Three were seen by the walk's sweep (seeds 34, 57, 85), none by a person. That is why the guards stay.
- **Saves:** 85 lines, less about 8 for the rows.
- **Confidence:** medium-high. The rows don't check that `stamp-new` keeps `:pass-floor` up to date; only the walk (invariant 3) does. Settle it by taking that `update` out and running `RECORD_FUZZ_SEED=34`.

### F3. Stop between a brace's end and the next tick: **shrink**
- `timeline/recording_test.clj:621` `pass-boundaries-test` (122 lines, 0.23 s): drop lines 694 to 722, two blocks, 29 lines.
- **Conditions:** Stop (ordinary) in the one tick after the brace's or loop's end (rare: a window of at most 16 ms per Stop).
- **Harm:** minor: a pass up to one tick too long.
- **Origin:** `2b085a75` (review) and `16c11ab2` (sweep seed 127).
- **Also covered:** exactly, by `recording-boundary-test/a-stop-closes-the-open-pass-test` ("a stop past the loop's end", "past Punch's end") and by the walk's invariant 15. The guard stays.
- **Confidence:** high.

### F4. The save that reads back differently, and the disk that throws: **fold and shrink**
`state/persistent_test.clj`. Saved-file loss is real, so every guard stays. The same two faults are staged several times.
- **Fold** `:1205 a-read-back-that-differs-refuses-test` (18 lines) into `:970 write-project-says-why-test`, whose last branch refuses a different read-back and checks the file's bytes. Only its "NaN reads back as 0.0" row is unique, and it needs a serializer that turns NaN into 0.0. Origin `b598d5d9`, by reading.
- **Shrink** `:887 rejected-save-preserves-existing-archive-test`: drop lines 910 to 921 (12), the failing writer and the wrong writer, both in says-why. Move its "no temporary file left" check into says-why's `kept?`.
- **Shrink** `:942 a-save-is-forced-to-disk-…`: drop its second branch (6 lines), a throw inside the save as "a full disk" is. Keep the order, forced then moved.
- **Conditions:** a write that reports success and reads back as another valid show (rare). **Harm:** loss, hence fold, not cut.
- **Confidence:** high for the shrinks, medium for dropping the NaN row.

### F5. NaN in a recording's own stamps: **cut both**
- `timeline/recording_spans_test.clj:496` `a-stamp-that-isnt-finite-leaves-the-open-pass-drawn-test` (14 lines) and `:511` `a-start-that-isnt-finite-is-folded-once-test` (11 lines).
- **Conditions:** unreachable. Stamps and starts are made by the clock and never saved. Their inputs are read finite: `ex/bpm`, `cue-timing/tempo`, `playback/seek-beat`, `model/loop-brace`. The second test's commit says so: "The clock keeps starts finite today."
- **Harm:** minor: the overlay is not drawn, or costs more, until the pass is written.
- **Origin:** `b8fb4200`, `e24ffd05`, both review nits.
- **src:** two expressions in `timeline/recording_takes.clj`: the `isFinite` branch at 385 becomes the plain `max`; `Double/compare` at 491 becomes `==`.
- **Confidence:** medium-high. Refuted by any path that puts NaN into a run's `:accumulated-beats`.

### F6. Capture's two clock corner cases: **cut both**, and one **fold**
`timeline/recording_test.clj`.
- `:1314 capture-step-starts-fresh-when-the-log-went-back-test` (10 lines): **unreachable**. `persistent/reset-session` keeps `:next-seq` over New and Open, pinned by `recording-handlers-test/capture-after-new-test`. The only other way back is a new app in the same JVM, and both `show-clock/start!` and `start-test!` call `reset-runtime!`. The same commit (`c2affaca`) added both fixes, so this is the second lock on one door. src: the `(< last-seq stamped-to)` half of the first `cond` test in `capture-step`. Confidence high.
- `:1325 capture-step-clamps-a-restart-ticks-stamps-test` (10 lines): a transport restart (ordinary) + a press dated back across it, handled in the same tick (rare). Without the clamp a stamp is a few hundredths of a beat below 0: minor. By reading. src: `capture-stamp-new`'s `floor` argument, about 2 lines. Confidence medium.
- `:1344 capture-mark-is-what-the-take-holds-test` (11 lines): **fold** into `:1303 capture-takes-what-came-after-the-last-tick-test`, which stages the same instant and was seen in 24 of 200 seeds. Add the second Capture there, about 4 lines. Confidence medium-high.

### F7. `flush!` on an interrupted thread: **cut both**
- `state/rig_store_test.clj:228` `flush-on-an-interrupted-thread-returns-false-and-keeps-the-flag-test`, 15 lines, < 0.01 s.
- **Conditions:** unreachable in the shipped app. `rig-store/flush!` has three callers: `app/stop-rig-file!`, the `:rig/flush` effect on the pool, and the shutdown hook. I grepped src for `.interrupt`, `shutdownNow` and `future-cancel`: none targets a thread in one of them, except a pool being shut down. A REPL interrupt can.
- **Harm:** none left to guard. `stop-rig-file!` already catches the exception, logs it and unlocks; `:rig/flush` has the same event for `:done` and `:failed`.
- **Origin:** `e70782b3`, by reading.
- **Also covered:** `app-lifecycle-test/stop-on-an-interrupted-thread-still-lets-go-of-the-rig-test`, which should still pass.
- **src:** the `InterruptedException` catch, 3 lines, and its words in the docstring. `events/flush!`'s own catch is a different case: `stop!` doesn't wrap that call.
- **Confidence:** high.

### F8. Tests that pin nothing in src: **cut test**
- `timeline/recording_spans_test.clj:361` `an-entry-kind-neither-knows-is-ignored-alike-test`, 12 lines. Unreachable: the log is never saved, and `recording_capture.clj` makes every kind. The random walk in the same file already generates `:no-such-kind`. Origin `1c2edd1f`, a review. Confidence high.
- `state/controller_setup_test.clj:167` `a-result-after-new-or-open-still-saves-the-machine-setting-test`, 14 lines. New or Open (ordinary) while a MIDI connect or an OSC start is in flight (rare). Minor: a device to pick again. It guards against a document check that `handlers/input.clj` no longer has. Origin `1b73d32c`, a review. Confidence medium. Refuted if connects often take seconds.

### F9. Names already taken within the same second: **shrink**, with their src
- `state/recovery_store_test.clj:187-190` (4 lines) and `recovery_store.clj` `unique-target` (7 lines). A copy is set aside at most once per launch, because the offer closes.
- `state/rig_store_test.clj:81-84` (3 lines; keep the wrong-shape check) and the `-2, -3` names in `rig_store.clj` `keep-aside!` (about 3 lines). The rig is read once per launch.
- **Conditions:** two launches in one second, or a clock set back onto the same second (rare), each with a broken rig or a declined copy (uncommon).
- **Harm:** loss, but of a file already broken or declined. `Files/move` refuses to overwrite, so the older one is safe.
- **Confidence:** medium. This touches saved files, so it needs its own decision.

### F10. Small ones
- `state/rig_store_test.clj:310` `zero-delay-submit-always-writes-its-document-test`: **shrink**, drop lines 322 to 329 (8), a superseded rig, which `writer-keeps-only-the-newest-test` has. Keep the first block: it is the only check that the rig is kept before its write is scheduled, and the harm is loss.
- `timeline/take_edits_test.clj:479-486`: **shrink**, 8 lines. Its own message says "no item kind does this today".
- `state/serialization_test.clj:154-156` and `duplicate-content-zip` (102 to 104): **shrink**, 7 lines with the blank, and 3 in `load-strict`. A zip naming `content.edn` twice has to be crafted: the app's writer can't make one. Minor. Confidence medium.
- `rekordbox/xml_test.clj:121` and `:139`: **fold** into one table of bad attributes, about 15 lines. Same reader, `1e300` in one and `Infinity` in the other. rekordbox writes neither.

### Dead code met on the way
`!submitted` and `:n` in `rig_store.clj` `submit!` guard nothing. Every submit holds the `!pending` lock and the writer only sets it to nil, so `(when % (assoc % :task task))`, as `recovery_store.clj` has it, is enough. About 3 lines, not in the totals.

## 3. Keeps and close calls

No row scores 5 or more except F7, F4's `a-save-is-forced-to-disk-…` and the first one here.

- `recovery-store-test/clear-after-a-write-in-flight-leaves-nothing-test` (6.0): Save while the recovery copy is being written is one uncommon condition; without the order a stale copy is offered at the next start.
- `rig-store-test/flush-waits-for-an-in-flight-write-test` (4.0): Exit within a second of a rig edit is ordinary; loss.
- `recording-test/a-late-input-before-a-wrap-…` (4.0): performers hit the downbeat, which is where loops wrap. Ordinary, and the one end-to-end test the F2 folds lean on.
- `recording-test/a-press-in-a-pass-under-a-sixteenth-is-kept-test`: Stop just after a wrap is likely enough, and the take is lost without it.
- `recording-test/a-voice-never-starts-before-its-last-ended-test`: rare, but 8 lines of plain data.
- `recording-test/a-chased-show-ignores-punch-test`, `chase-episode-change-is-no-boundary-test`: ordinary settings together.
- `history-test/transaction-source-scoping-test`, `stale-transaction-test`: ordinary presses, pure.
- `recovery-store-test/a-refused-write-logs-once-test`: one uncommon condition (a full disk), minor. Close: about 20 lines for one log line instead of many.
- `persistent-test/unreadable-default-show-starts-empty-test` (11 lines): **the closest call.** It needs a broken install, which `dev/jar_smoke.clj` checks for. But without it the app may not start, and an empty show from `nil` is used by three other test files. If the owner wants it out, the notice in `app.clj` and `menu.clj` and `menu-file-handlers-test:393` go too.
- `core-test/swap-in-epoch-writes-only-into-that-epoch-test` and `init-starts-an-epoch-…`: they matter only when an app restarts in one JVM (dev and tests). The mechanism belongs to `events/core.clj`, so judge it with the events area's "retired app" tests.
- `core-test/pinned-cljfx-root-snapshot-test`: a tripwire for a cljfx upgrade, not a rare failure.
- Bad saved numbers in `shows-test`, `playback-test`, `settings-file-test`, `model-test`: kept by rule. `a-start-that-isnt-…` and `a-length-that-isnt-…-never-chases-test` could be one table, for about 4 lines.

## 4. Where the script misled

- **Too high:** nothing badly. `clear-after-a-write-in-flight…` (6.0) and `flush-waits-for…` (4.0) are plain keeps: a gate alone means "slow disk" as often as "coincidence".
- **Too low:** F5 and F8's first test were not listed at all, and `capture-step-*` and `capture-mark-*` weren't either. They are plain data with no redefs. `a-seek-before-the-run-starts…` and `entries-before-the-first-tick…` were also missing.
- **Long tests hide branches:** `pass-boundaries-test` scored 3.0 for its name words, not for the two branches that matter.
- **Signals that would help:**
  - `##NaN` or `##Inf` in a test whose namespace reads no file and no saved field;
  - words in test strings: "no … does this today", "review probe", "nit", "the reviewer's", "(… seed N)", "before the tick";
  - made-up values such as `:no-such-kind`;
  - score each `testing` block of a test over about 60 lines on its own.
