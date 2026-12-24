# Verify 1: the shutdown cluster

Code at `5ee1aba6`. *Ran* means mutated copies under `/tmp`, on mac-arm, one JVM at a time, one run each. No UI suite was run, so every UI verdict is *Read*.

## 1. The shared claim: can anything interrupt a thread that stops, drains, flushes or releases?

**In the shipped app, no. By hand in a REPL, yes.** *Read*, except where § 3 says *Ran*.

| Path | Thread that stops | Can it be interrupted? |
|---|---|---|
| Quit (`:system/exit` → `exit!` → `stop!`) | `laser-show-events` | No. Its executor is never shut down, and nothing holds the thread but `on-event-thread?`, which compares it |
| A failed start (`stop-after-failed-start!`) | main | No |
| JVM shutdown hooks (`drain!`, `rig-store/flush!`) | two hook threads | No. Nothing in `src` keeps them to interrupt |
| `:rig/flush` | `laser-show-effects` pool | No. The pool is never shut down, and nothing cancels the Future |
| Reload (`:dev/reload`, `reload-app-code!`) | none | It stops nothing |
| Test runner, UI fixtures | the test's thread | No. Neither has a timeout that interrupts |
| A person's or agent's nREPL eval of `(stop!)` | the nREPL session | **Yes**: an interrupt by hand, or `nrepl_eval.clj` at its timeout (120 s by default) |

What `src` does interrupt: the gamepad's poll thread, a discovery job, the `output-status` and `output-lifecycle` threads, and the `common.worker` executors. The other `.interrupt` calls set the caller's own flag again. beat-carabiner's core has no interrupt; beat-link's are in its own `stop`, `shutDown` and `timelineChanged` methods, on its own threads.

**Two waits do get interrupted for real. Don't sweep them up with the rest:**
- **The lifecycle thread inside `stop-all!`.** `drain!` calls `.shutdownNow` on it when a Stop outlasts the wait. `streaming_engine_test.clj:886` `stop-all-interrupted-still-joins-each-engine-test` covers it, and walk seeds 157 and 178 found it. 08 lists it as "same premise": it isn't. **It stays, and so do `join-until` and `restore-interrupt!`.**
- **The devices worker inside `stop-ltc!`.** `worker/stop!` interrupts it after 1 s, so `worker/join-fully`'s loop has one real path. Keep it, though no test of it is left after the cuts.

**Walk seed 1 was staged, not a real path.** `99329b16` added the walk's `:interrupt` choice in the same commit as the fix. The step makes a thread and interrupts it itself. Seed 1 went red because the new step does what the two new tests do. The commit names "app stop, the shutdown hook, a test" as interrupted callers, but nothing interrupts the first two. 01 § 2.5 is right.

## 2. Verdicts

| Finding | Tests | Area said | Verdict | Test lines | Src lines | Light, saved files or `Safety-reviewed` |
|---|---|---|---|---|---|---|
| 01 § 2.1 | `drain-stops-an-engine-it-raced-to-start` | cut test | **milder: fold to one variant** | about 25 of 67 | 0 | yes: light |
| 01 § 2.4 | `drain-during-a-slow-stop-…` | cut test | confirmed | 36 | 0 | yes: light |
| 01 § 2.5 | `drain-interrupted-before-…`, `-during-…` | cut test | confirmed | 26 | 0 | yes: light |
| 02 F1 | `release-on-an-interrupted-thread-…` in devices, link, djlink | cut both | confirmed | 64 | in 08 # 1 | no |
| 02 F1 | gamepad `stop-on-an-interrupted-thread-…` | cut test | confirmed | 17 | 0 | no |
| 02 F1 | djlink `interrupted-start-leaves-the-interrupt-set` | cut both | **milder: cut test, keep the line** | 21 | 0, not 1 | no |
| 02 F3 | three `a-stopped-apps-…` | cut test | confirmed | 51 | 0 | no |
| 02 F4 | `a-connect-that-finishes-after-release-…` | cut both | confirmed | 20 | 4 | no |
| 02 F4 | `release-during-a-repeated-connect-…`, `a-port-opened-during-release-…` | cut test | confirmed | 36 | 0 | no |
| 02 F5 | four "again" and "after release" blocks | shrink | confirmed | 32 | 0 | no |
| 03 F5 | `what-a-retired-instance-continues-inline-…` | cut both | confirmed | 21 | 2 | no |
| 03 F6 | `events/flush!` interrupted | cut both | confirmed | 6 | 4 | no |
| 03 F8 | `shutdown-lets-go-of-the-rig-lock-…` | fold | confirmed | about 22, not 25 | 0 | yes: the rig's lock |
| 05 F7 | `rig-store/flush!` interrupted | cut both | confirmed | 15 | 3 | yes: the rig's last write |
| 06 R5 | two show clock stops, and their helper | cut test | confirmed | 39 | 0 | no |
| 07 F2 | four `retired-*` and `old-and-new-*` folds, one shrink | fold, shrink | confirmed | 161, and 14 of helpers | 0 | no |
| 07 F9 | `stop-on-an-interrupted-thread-still-lets-go-of-the-rig` | cut test | confirmed | 15, and 8 of `with-temp-rig` | 0 | yes: the rig's lock |
| 08 # 1 | `worker/stop!` interrupted | cut both | confirmed | 58 | 5 | no |

None of the origin commits I read carries a `Safety-reviewed` trailer.

## 3. What the mutations showed

**A. All the src cuts at once** (*Ran*: 11 namespaces, 255 tests). I removed the catches in `worker/stop!`, `events/flush!`, `rig-store/flush!` and `recovery-store/discard!`, djlink's `.interrupt`, link's late-connect branch, and `run-inline`'s `retired` check. Red: the interrupt tests of worker, devices, link, djlink, `events/flush!` and `rig-store/flush!`, and `a-connect-that-finishes-after-release-…`. All are on the cut list, and nothing else failed. So the src goes cleanly as far as these namespaces show.

- `what-a-retired-instance-continues-inline-…` **stayed green without its guard**: `guard-all` already drops the effects. It pins nothing in `run-inline`.

**B. The output runtime** (*Ran*: the walk at its 10 default seeds, and `output-lifecycle-test`).

| Mutation | Walk | `output-lifecycle-test` |
|---|---|---|
| no catch in `await-termination` (§ 2.5) | **red**, seeds 1 and 4 among them: "drain! threw", "left … in the registry", "projector(s) wanted" | not run |
| no `stopped?` fallback and no second wait (§ 2.4) | **red**, seed 1 step 14: "drain! left … in the registry" | only `drain-during-a-slow-stop-…` red |
| no second wait alone | green | green |
| `se/start!` outside the lock (§ 2.1) | **green** | the raced-start test red, and `failed-start-…` because I dropped its `try` too |

- §§ 2.4 and 2.5 are covered by the walk's default seeds, not only by the model.
- `drain!`'s second wait (`CLOSE_MS`) is pinned by no test today, before any cut. That isn't a reason to keep § 2.4's test, which doesn't pin it either.

## 4. Reasoning where it isn't plain

### 01 § 2.1, Quit races a start: milder, fold
- **"Covered" doesn't hold.** With FV7 put back, the walk and every other lifecycle test stay green. What is left is a TLA+ invariant, which checks the model, and `replays/fv7.clj`, which CI doesn't run.
- **Harm is smaller than "light" on Quit.** `stop!` stops the show clock first, and a snapshot over 250 ms old gives a dark frame. `drain!` has then waited at least 2 s. On a kill or logout the hook runs while the clock still ticks, so the late engine can be lit until the JVM halts, with no close pair.
- Rare with light, and uncovered, is a **fold** in the skill's table. Keep `:start-returns-after-the-drain`. Drop the other variant with `after-start`, `drain-stopped`, `after-stop`, the `stop-all!` redef and the `if inside?` branch: about 25 lines.
- **To cut it whole**, the owner would have to accept that only the TLC run guards the lock.

### 02 F1, djlink's interrupted start: milder
The test goes: it asserts only a flag that nothing reads. But this interrupt is real (`release!` interrupts a slow CDJ start), and `clojure-practice` § 5 says to restore the flag. Deleting one line to break a house rule isn't worth it.

### 02 F4, a connect that finishes after release: confirmed, with a harm to know about
`bc/disconnect` also stops the Carabiner process that beat-carabiner started. Without the branch, a Quit during a connect can leave that process running. An ordinary Quit may do the same: the library stops it on another thread 100 ms later, `Runner` has no shutdown hook, and the JVM may be gone by then (*Read*, not tried). The next launch connects to the one left running.

### 02 F5: better covered than it says
`app-lifecycle-test/stop-writes-nothing-and-closes-each-device-once-test` stops twice, counts the closes, and checks that devices and Link refuse a request after stop. It has to stay.

### 02 F3 with 07 F2: what goes when both land
Together they remove the tests that a late result from MIDI, Link, a scan or a learn goes to the app that asked. A src change to the global `dispatch!` there could go unnoticed. It would matter only with two apps in one JVM, so I confirm both.

### 07 F2 leans on tests that 03 cuts
It cites six `core-test` tests as cover. 03 F1, F2 and F5 cut three of them. The other three are enough: `a-retired-instance-does-nothing-test` sends a retired app `:file/exit` and checks that nothing exits, `an-event-running-as-its-instance-retires-…` covers effects under way, and `an-instance-writes-only-into-its-own-context-test` covers writes. **Those three must stay if F2 lands.**

### 06 R5, 05 F7, 07 F9 and 08 # 1 cite each other
R5 and 05 F7 cite 07 F9's test, and 07 F9 cites 08 # 1's. All four go, so none of that counts as cover. The cuts stand on § 1's proof alone. That `stop!` lets go of the rig's lock is still checked by `rig-report-test/rig-status-line-says-saved-test`, which restarts on the same rig file and waits for "Rig saved" (*Read*).

### 03 F8: confirmed
The test that stays calls `stop-rig-file!` on its own thread. Checking the lock during the wait needs a `future`, so about 7 lines come back.

### Missed by every area
`recovery-store/discard!` (`recovery_store.clj:144-146`) has the same catch, 3 lines, with no test. `exit!` calls it on the event thread. It goes with the rest. It touches saved files.

## 5. What goes together, in order

Ask the owner one question first: **"Only an nREPL interrupt can reach the thread that stops the app. Is that worth guarding?"** If the answer is no:

1. **Tests with no src change:** `gamepad_test.clj:207`; `show_clock_test.clj:133-173` (both tests and `input-clock-thread`; the second, a slow tick, doesn't depend on the question); `output_lifecycle_test.clj:659` and `:672`; `djlink_test.clj:146`.
2. **One commit, the worker:** `worker_test.clj:118-174` and its `Thread$State` import; `devices_test.clj:456`; `link_test.clj:495`; `djlink_test.clj:126`; with `worker.clj:85-90` and the docstring's sentence. These four tests fail without the catch.
3. **One commit, the flushes:** `app_lifecycle_test.clj:603`; `core_test.clj:360`; `rig_store_test.clj:228`; with the catches in `events/flush!`, `rig-store/flush!` and `recovery-store/discard!`, and "interrupted" in their docstrings and in `write-state!`'s message. `app_lifecycle_test.clj:603` fails without `events/flush!`'s catch.
4. **Keep:** `join-fully`, `join-until`, `restore-interrupt!`, `stop-all-interrupted-…`, djlink's `.interrupt`, and `drain!`'s interrupt handling with the walk's `:interrupt` step. The walk drives that one, and taking its draw out would change every seed.

These don't depend on that answer:

5. **Link:** `link_test.clj:145` and `:166`, with `link.clj:312-315`, which becomes `false`.
6. **Retired app:** `core_test.clj:470` with `run-inline`'s check; 02 F3's three tests; then 07 F2. `with-temp-rig` goes once both step 3 and 07 F2 are in.
7. **The rest:** 02 F5's blocks, `devices_test.clj:438`, 03 F8's fold, `output_lifecycle_test.clj:1054`, and § 2.1's fold.

No step changes `streaming_engine.clj` or `output_runtime.clj`, so none needs the TLC run or the 200-seed sweep. The UI suite has to run after steps 3 and 6.

**If the owner answers yes,** the interrupt tests in steps 1 to 3 stay: 12 tests, 237 lines with the worker's helpers, 12 src lines. `stop-warns-of-a-tick-…` can still go.

## 6. What survives

| | Tests | Test lines | Src lines |
|---|---|---|---|
| Whole tests that go | 26 | about 588 | 18 |
| Shrunk, or folded to a variant | 6 | about 99 | 0 |
| **Total** | **32** | **about 687** | **18, or 21 with `discard!`** |

Against the areas' figures for the same findings, that is about 45 test lines and 1 src line fewer. Refuted: 0. Milder: 2. The rest are confirmed.
