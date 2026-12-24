# 01: `test/laser_show/backend/`

*Read* throughout, at `5ee1aba6`. No test was run. One scratch script replayed the output walk's seeded step generator, to see which steps its default seeds take. Paths are under `test/laser_show/backend/` and `src/laser_show/backend/`. Seconds are the rows file's (slowest OS in CI); "~" is my estimate.

## 1. Summary

The area has 262 tests in 16 files. I read about 230 of them; `idn_stream_test`, `test_pattern_ceiling_test` and a few multi-engine tests I judged by name. All rows at 3 or more were judged.

| Verdict | Tests | Test lines saved | Seconds saved |
|---|---|---|---|
| cut both | 1 | 15 | 0.05 |
| cut test | 17 | about 400, helpers included | about 10.4 |
| fold | 14, of which 12 go | about 87 | about 1.7 |
| shrink | 3 | about 63 | about 0.9 |
| **total** | **35** | **about 565** | **about 13** |

Src: about 13 lines go with the one **cut both**. The cuts also make four larger simplifications possible (§ 2.12), about 40 more lines. Those are a separate decision, since each needs the TLC run and the walk's sweep.

**What the walk covers, by default seeds (1 to 10):** 8 `:drain` steps (4 interrupted before, 2 during, 2 plain), 15 `:block-send` (2 of them `:reopen` with `:ignores-close?`), 4 `:slow-on-error`, 4 `:block-buffer-state`, 2 `:block-close`. **At 200 seeds (`nightly.yml`):** 162 drains (63 before, 52 during), 217 block-sends (28 `:reopen` with `:ignores-close?`), 61 slow-on-errors, 74 block-buffer-states. A step being taken doesn't prove that it lands in the rare window, so where that matters I also name the model's invariant.

## 2. Findings

### 2.1 Quit races a start: **cut test**, 67 lines, 1.00 s
`output_lifecycle_test.clj:1179` `drain-stops-an-engine-it-raced-to-start-test` (5 lines), with its only helpers `raced-start-wait!` (:1115, 6) and `drain-racing-a-start` (:1122, 56).
- **Conditions:** Quit while a sync runs (uncommon) + the sync outlasts `drain!`'s 2 s and then its 500 ms (rare: it needs several slow closes first, as `se/start!` calls no driver) + both waits end between the register and the start (rare: microseconds, once per Quit).
- **Harm:** light, but only until the process exits.
- **Origin:** `1e3b3c5f`, FV7, found by the model, not seen.
- **Covered by:** model invariant `NothingRunsAfterDrain` (`OutputRuntime.tla`, steps `RegisterAndStart` and `DrainWaitGivesUp`) says exactly this and holds; `replays/fv7.clj` stages it on the real engine. `drain-during-a-sync-closes-what-started-test` keeps the likely half.
- **Guard:** keep. Registering and starting under one lock is the simple shape.
- **Confidence:** high. Refuted by a `drain!` caller with a short timeout: `app.clj:310` and the shutdown hook both pass 2000.

### 2.2 A stopped engine's late outcome: **cut test** 71 lines, 1.02 s; **shrink** about 33 lines, ~0.5 s
- **Cut** `output_thumbnail_test.clj:323` `old-return-cannot-revive-a-retired-session-test` (71).
  - **Conditions:** a send stuck past Stop's 1 s join (uncommon) + Stream again before it comes back (uncommon) + it then returns or throws (same cause as the first).
  - **Harm:** none on screen. The slot is per engine, and `output-runtime/start-engine!`, the only src caller of `se/start!`, builds a new engine every time. The old engine's late outcome lands in a slot that nothing reads, so the test pins what can't go wrong.
  - Its last blocks are covered: the reopen by `recovery-empty-or-unknown-test`, and `:off` once nothing streams by the `stop!` that `a-stopped-run-s-late-…` keeps.
  - **Origin:** `ef8393e0`, by design, not seen. **Confidence:** high.
- **Shrink** `:395` `a-stopped-run-s-late-outcome-isn-t-its-replacement-s-error-test` (52). Drop the first two `testing` blocks and `held-across-a-restart!`; keep the third, "an error the old run left isn't the new run's", which is an ordinary Stop then Stream after a failure.
  - **Conditions:** as above. **Harm:** minor: a wrong error on the card until the new run's next send, about 16 ms.
  - **Origin:** `6aad841f`, follow-up B10, by reading.
  - **Covered by:** walk inv 5 (`reported-by-its-engine!`), which fails when any `[:engine id]` report or ok comes from a thread other than the registry engine's.
  - **Confidence:** high.

### 2.3 A `{:reopen? true}` throw or a slow `:on-error` across Stop: **cut test**, 98 lines, 2.54 s
All in `streaming_engine_stop_test.clj`. With them go the helpers `stop-test-park!` and `stop-test-closed?`, and the harness's `:hold-until`, `:stopped-at` and `:thread` (about 11 lines).

| Test | Lines, s | Conditions beside Stop (ordinary) | Harm | Covered by |
|---|---|---|---|---|
| `:112 a-reopen-throw-after-stop-leaves-the-close-to-the-stop-test` | 26, 1.16 | a send in flight asks to reopen after Stop (rare) + a close slower than what is left of the join (uncommon) | minor: a dead session's close isn't waited for | nothing exactly: `CloseAtMostOnce` and steps `TakeLeaves`/`CloseClearsSession` model the hand-over, not the wait |
| `:139 a-reopen-throw-after-the-stop-gave-up-is-closed-once-test` | 10, 0.61 | a send outlasts the join (uncommon) + it then throws (rare) + the throw asks to reopen (rare) | minor: a double close | `CloseAtMostOnce`; walk `:block-send` with `:then :reopen :ignores-close? true`, checked as C-4 "closed again" |
| `:186 a-slow-on-error-past-the-close-sends-no-recovery-test` | 25, 0.36 | a driver call throws just before Stop (uncommon) + its `:on-error` lasts over a second (rare) | minor: `[]` to a closed session | `NoLoopCallAfterClose` (its row is this trace, FV3); walk `:slow-on-error` at 1100 and 1500 ms, checked as C-3 |
| `:212 a-reopen-throw-takes-the-session-at-once-test` | 26, 0.41 | a reopen throw (uncommon) + the 250 ms status poll in the microseconds before `drop-session!` (rare) | minor: one `:status` on a dead session | the owner accepted what is left of this race as FV6 (`NoCallAfterReopen`) |

- **Origin:** `4f95ac73`, `6c8386e8`: the model and its review, none seen.
- **Guard:** keep in this step (§ 2.12 has the option): `mark-dead!`'s `@running?` and CAS, and `recover!`'s second `(when @running? …)`, are a term each.
- **Confidence:** high for the last three, medium for the first, since nothing else pins its wait. Refuted if a real driver's close after a reopen throw does something that must finish before exit.

### 2.4 `drain!` during a slow Stop: **cut test**, 36 lines, 1.26 s
`output_lifecycle_test.clj:1054` `drain-during-a-slow-stop-closes-every-session-test`.
- **Conditions:** sends and closes that all block (uncommon, one cause) + Quit while that Stop runs (uncommon) + the Stop outlasts `drain!` (rare at 2 s).
- **Harm:** minor. The registry's leftovers matter only to a Stream after `open!`, which is a dev restart; the owner accepted the open session at exit as FV13.
- **Origin:** `b4c0ad2a`, an agent-practices review, by reading.
- **Covered by:** walk `:drain` at 0, 50 and 250 ms with `:block-send` and `:block-close` pending: it checks "drain! left … in the registry", inv 3 (every session closed) and, after `open!`, inv 2. `stop-all-interrupted-still-joins-each-engine-test` keeps the interrupted-join half.
- **Guard:** keep `stop-engines!`'s `stopped?` (2 lines; model step `StopEnginesDissoc`).
- **Confidence:** high.

### 2.5 An interrupted `drain!` caller: **cut test**, 26 lines, 0.96 s
`output_lifecycle_test.clj:659` `drain-interrupted-before-it-…` (12) and `:672` `drain-interrupted-during-a-slow-sync-…` (14).
- **Conditions:** the thread calling `drain!` is interrupted: **unreachable** in the app. `drain!`'s callers are `app/stop-streaming!` (from `exit!`, an effect on the event thread, and `start-test!`) and the shutdown hook's own thread. I grepped `src` for `.interrupt`, `future-cancel` and `shutdownNow`: each targets its own current thread, the gamepad thread, a discovery job, the output executors or a `common.worker` executor. None can reach those callers. Only an nREPL interrupt of `(stop!)` can.
- **Harm:** light in name (engines keep sending), in a dev REPL.
- **Origin:** `99329b16`, by reading.
- **Covered by:** walk `:drain` with `:interrupt :before` and `:during`, checking the throw, the kept flag, the registry and `:wanted`. That commit records walk seed 1 step 9 going red on the bug, and the default seeds still take that step (seed 1 has three interrupted drains).
- **Guard:** keep; the walk uses it.
- **Confidence:** high.

### 2.6 A late dark frame after a slow `:ready?`, and a second Stop: **cut test**, 37 lines, 2.06 s
`streaming_engine_test.clj`.
- `:1011 late-dark-frame-after-a-slow-ready-goes-nowhere-test` (10, 0.80 s), `ready-once-closed` (:1003, 7) and `late-tail-held-engine`'s `ready-of` (2).
  - **Conditions:** a lit send returns in the last 50 ms before the deadline (rare) + a device-paced driver whose `:ready?` then blocks past it (rare). No driver in the repo has `:ready?`, which is why the owner accepted FV4 and FV8.
  - **Harm:** minor. **Origin:** `35e27a1c`, by reading.
  - **Covered by:** `NoLateDarkAfterClose`, whose row records that it breaks without this check. **Confidence:** high.
- `:1022 a-second-stop-keeps-the-first-stops-deadline-test` (16, 1.26 s) and `second-run` (2).
  - **Conditions:** a send stuck at Stop (uncommon) + a second stopper inside the first's 1 s join (rare). `drain!` waits 2 s for the lifecycle thread before it stops anything, and the join ends within 1 s. So the second stopper has to be the shutdown hook, from a kill or logout that lands during Quit's own `drain!`.
  - **Harm:** light in name: a tail that misjudges its cutoff; `held?` still stops it once the session is closed.
  - **Origin:** `52a726a8`, by reading. **Covered by:** model step `StopAgain`, under every invariant. **Confidence:** medium.
- **Keep** `:994 lit-send-late-for-the-tail-gets-one-dark-frame-test`: the one real-engine test of the late `[]`, and it's about light.

### 2.7 A frame provider that throws: **cut test**, 20 lines, 0.22 s
`engine_wire_test.clj:176` `error-in-provider-keeps-the-engine-alive-test`.
- **Conditions:** unreachable. The only src caller of `create-driver-engine` passes `create-projector-frame-provider`'s fn, which catches every Throwable and returns nil. It could only escape from inside that catch.
- **Harm:** light, and pinned elsewhere: `not_a_frame_dark_test/an-engine-sends-anything-but-a-frame-dark-test` has an "a throw" row, and `send-error-keeps-the-engine-alive-test` pins that the thread survives an Error.
- **Guard:** keep: the same catch serves sends. **Confidence:** medium. Refuted if an add-on can supply a frame provider; I found no way.

### 2.8 A `:buffer-state` that outlasts Stop: **cut test**, 18 lines, 1.26 s
`streaming_engine_pull_test.clj:192` `pull-no-send-after-close-from-blocked-buffer-state-test`.
- **Conditions:** a `:buffer-state` that blocks over a second, though the contract says it returns at once from memory (rare) + Stop during it (ordinary).
- **Harm:** minor: a send to a closed session. **Origin:** `44cf96d0`, a review's fix round.
- **Covered by:** `NoLoopCallAfterClose` and `NoBufferStateAfterClose`; walk `:block-buffer-state` (100 to 1499 ms), checked as C-3.
- **Guard:** keep: `send-provided!`'s `@running?` serves every stop. **Confidence:** high.

### 2.9 `se/start!` throws: **cut both**, 15 lines and about 13 in src, 0.05 s
`output_lifecycle_test.clj:298` `failed-start-is-closed-and-reported-test`.
- **Conditions:** `se/start!` throws (rare). The test's "No buffer space available" came from the socket `start!` opened when the test was written (`5dce1326`); `:open` has since moved to the streaming thread. What can still throw is "Engine already running", which a new engine can't hit, and `Thread.start` out of native threads.
- **Harm:** minor by then: one card stays on "starting" and the sync's later projectors don't start, until Stop and Stream. `run-next!` still logs it.
- **Covered by:** the reachable failures have their own tests: `one-bad-projector-…`, `missing-driver-…`, `failing-open-…`.
- **Src that goes:** the inner `try`/`catch` in `register-and-start!` (4 lines), the `try`/`catch` in `start-engine!` (5), and in `streaming_engine.clj` the `try`/`catch` around the thread in `start!` (4), plus "or throws leaving none" in its docstring. No other test or caller uses them.
- **Needs:** the TLC run and the walk's sweep, and one clause of the `RegisterAndStart` row's text.
- **Confidence:** high for the test, medium for the src.

### 2.10 Small cuts: **cut test**, 28 lines, 0.04 s
- `output_lifecycle_test.clj:848` `a-thread-not-yet-started-is-starting-not-ended-test` (5). A status poll in the microseconds between `:thread` and `.start` (rare); minor, one wrong label for 250 ms. It **was seen** (`4a3d26a9`, a Linux CI run), but `projector-status-picks-the-first-that-holds-test` has the `:thread :new` row, `thread-state-reads-the-thread-once-test` maps NEW to it, and walk inv 9 samples it every millisecond. High.
- `streaming_engine_test.clj:80` and `:87` `engine-creation-with-null-host-test`, `-blank-host-test` (6 each). Unreachable: `output-runtime/wanted` and `create-engine-for-projector` both refuse such a host. They assert only that a map holds what was put in it. High.
- `streaming_engine_test.clj:931` `reopen-gets-no-dark-tail-test` (11). A likely case, but a copy: `reopen-error-closes-and-reopens-test` checks the same call order, `:close` straight after the failed send. High.

### 2.11 Folds and shrinks

| What | Stays | Saves |
|---|---|---|
| **fold** the after-Stop throws in `streaming_engine_stop_test.clj`: `:105`, `:150`, `:156`, `:162`, `:174` (38 lines). Stop + a throw in its last ms (rare); light | one table test with rows: send, first send, `:ready?`, `:buffer-state`, each to 3 `[]`; send with `:reopen?`, to none. The first-send and `:ready?` rows could go too | about 18 lines |
| **fold** three tests of one setup, a send stuck past the join: `streaming_engine_test.clj:649`, `:943`, `:1039` (29 lines) | `stuck-send-gets-its-close-without-a-tail-test`, taking the warning and "closed at the deadline, not before" | about 14 lines, 0.22 s |
| **fold** three IDN host tests: `multi_engine_test.clj:63`, `:72`, `:81` (24 lines) | `engines-skip-invalid-hosts-test`, which already checks nil and blank; add the `"   "` row | about 23 lines |
| **fold** `output_lifecycle_test.clj:540` `stop-does-not-wait-for-a-host-lookup-test` (14 lines). Slow DNS is one likely condition and harm is stuck, so the behaviour must stay pinned | `stop-does-not-wait-for-a-blocking-open-test`: IDN's lookup runs inside `:open` (`idn/driver.clj`), and `idn/driver_test` tests that. Medium confidence: the composition with the real driver is no longer tested | 14 lines, 1.15 s |
| **fold** `streaming_engine_test.clj:659` `driver-error-calls-on-error-then-blanks-test` (15 lines), a likely case | `error-without-reopen-keeps-the-session-test`: same calls, plus the session is kept | about 12 lines, 0.04 s |
| **fold** `streaming_engine_test.clj:953` `never-sent-gets-no-tail-test` (6 lines) | `open-sees-cancelled-after-stop-test`'s second half, which checks the same `[:open :close]` | 6 lines, 0.30 s |
| **shrink** `output_lifecycle_test.clj:981` `busy-open-says-in-use-test` (40 lines): drop "a send that says busy", "an error that isn't busy after a busy one" and the row without a holder. Minor: a label | the holder row; `busy-message-test` and `projector-status-picks-…` have the words and the `:busy?` rule | about 21 lines, ~0.4 s |
| **shrink** `output_thumbnail_test.clj:260` `only-a-return-renews-freshness-test`: drop the "driver isn't ready" block | the rest; `device-paced-driver-skips-a-tick-test` has the skip | about 9 lines |

### 2.12 Src simplifications the cuts make possible
Not counted above. Each touches `streaming_engine.clj`, so each needs `clj -M:tlc .agents/skills/verify-output-lifecycle`, `OUTPUT_WALK_SEEDS=200` and the model's rows changed. I'd put them to the owner as a decision of their own.
1. **Run and session tokens** (§ 2.2), about 25 lines: `owner-tokens`, `next-token`, `claim-run!`, `retire-run!`, `revoke-run!`, `owns?`, and the token tests in `record-outcome!`. An engine has one run and its sessions come one after another on one thread, so "is the slot still there" says the same. `preview.clj:192-219` uses the tokens as a repaint key and would need another.
2. **`mark-dead!`** and its `:taken`/`:left` (§ 2.3), about 6 lines: `drop-session!` could take the session while `@running?`. It widens the accepted FV6 race by a log call.
3. **The lock on `:stop-deadline`** (§ 2.6), about 4 lines in `start!` and `stop-engine!`, and a sentence of C-13.
4. **`join-until`'s sub-millisecond park**, about 4 lines: round the join up instead.

## 3. Keeps

- `streaming_engine_test.clj:886` `stop-all-interrupted-still-joins-each-engine-test` (8.0): seen (walk seeds 157 and 178); `drain!`'s `shutdownNow` really does interrupt that thread; light.
- `streaming_engine_test.clj:994` `lit-send-late-…` (6.5): light; the one real-engine test of the late `[]`.
- `dark_latch_test.clj:21` `a-late-release-never-undoes-a-press-test` (6.0): the kill latch; a press during a release is ordinary; light.
- `streaming_engine_test.clj:1062` `open-sees-cancelled-after-stop-test` (6.0): Stop during a slow connect, one uncommon condition.
- `output_thumbnail_test.clj:182` `recovery-empty-or-unknown-test` (6.5), **close call**: 77 lines for a caption (minor), but each block is one pulled cable or a replug.
- `output_thumbnail_test.clj:135` `success-publishes-…` (4.5): the ordinary path.
- `streaming_engine_test.clj:332` `frame-signal-loses-no-wakeup-test` (5.0): the window opens 60 times a second.
- `output_lifecycle_test.clj:154`, `:176`, `:200` (stop during start, start during stop, quick enables; 5.0, 5.0, 3.0): quick clicks, from probes that showed the races. `:154` takes 3.31 s, worth a look for time.
- `output_lifecycle_test.clj:218` `concurrent-event-cannot-lose-engines-test` (4.0), **close call**: engines no longer live in app state, so the lost update can't recur by construction. The probe saw it, though, and the harm is light.
- `output_lifecycle_test.clj:636` `drain-during-a-sync-…` (4.0): the representative for Quit during Stream.
- `engine_wire_test.clj:223` `failed-sends-leave-the-config-due-test` (5.0): a network that drops for 300 ms.
- `streaming_engine_stop_test.clj:82` `a-tail-send-that-throws-…` (2.5): Stop with the cable out.
- `streaming_engine_test.clj:1161` `poll-driver-status-ignores-what-throws-test` (3.0): an add-on's `:status` that throws.
- `output_runtime_test.clj:136` `thread-state-reads-the-thread-once-test` (3.0): the mapping's only direct test.
- `multi_engine_test.clj:525` `report-skips-does-not-copy-the-error-map-test` (4.0): a per-frame cost pin, not a rare failure.
- `multi_engine_test.clj:605`, `:641`, all of `calibration_dark_test`, `not_a_frame_dark_test` and `test_pattern_ceiling_test`: the safety stage, not judged.

## 4. Where the script misled

- **High scores that are keeps:** `stop-all-interrupted-…` (8.0) and `a-late-release-…` (6.0). An origin signal would have caught the first: its commit message names walk seeds. A message matching `seed \d+` or `CI's` could take points off.
- **Under-scored for its size:** `drain-stops-an-engine-it-raced-to-start-test` reads as 5 lines and is 67. Count the lines of helpers that only one test uses.
- **Finds scored under 3 or unlisted:** the nil and blank host tests (unreachable states as plain data), `never-sent-…`, `a-thread-not-yet-started-…`, and `error-in-provider-…` (2.0: unreachable because the real provider catches everything).
- **A signal that would help:** a `with-redefs` of a fn to make it throw, where nothing in that fn can throw any more. `failed-start-…` outlived the code that could fail; only `git show` of its origin commit says so.
- **Out of scope, noted:** the "waits for the next tick" tests in `multi_engine_test.clj` (`:942` to `:1053`, `:1114`) largely repeat what `engine-reads-no-app-state-test` proves. The window is ordinary and the tests are about `projector-frame`, which is in the safety stage, so I propose nothing.
