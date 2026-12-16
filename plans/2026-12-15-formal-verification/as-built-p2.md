# Formal verification, Phase 2: as built

**Branch:** `formal-verification/p2`, from `formal-verification/p1` at a0d02b10. Not merged, not pushed. No `src/` or `test/` file changed; `src/` is identical to 6f7df0f4 here.

## Commits

| Commit | Subject |
|---|---|
| ab9868ae | feat(verify): verify-output-lifecycle, TLA+ models of the engine's stop and close and of drain! |
| 6b6b0c06 | docs: the output lifecycle's model in FORMAL_VERIFICATION.md, a worked example per trigger, and its AGENTS.md line |
| 65cd2ec4 | docs(skills): breaks in a lane's own worktree, app-side hold points for replays, and where time may pass |
| 0f3ef91c | plan: formal verification Phase 2 as built |
| (last) | plan: as-built-p2's test results, its commits |

## What's there

- `.agents/skills/verify-output-lifecycle/`: `SKILL.md` (frontmatter, today's results, "does my change touch the model", the step table of 51 actions, the invariant table, `Sync: a0d02b10`, `Covers:`, bounds, time, left out, how to replay a red result, when to change the model), `OutputEngine.tla`/`.cfg` (P1, P1b, P2a–e), `OutputRuntime.tla`/`.cfg` (P3a–b). The specs hold no comments.
- `docs/FORMAL_VERIFICATION.md` "Models in this repo": what the model covers, P1–P3 in plain words, "does my change touch it", and one worked example per trigger, each from this code (B1–B5 below, FV5's fix, FV3's fix, Q2's wording, the shared stop deadline).
- AGENTS.md § Skills and Commands: one line.
- The create and maintain skills: three gaps fixed (Deviations).

`clj -M:tlc .agents/skills/verify-output-lifecycle`: about 15 s wall on the owner's Mac (Apple silicon, Java 25.0.5, nothing else running): OutputEngine 205,326 states in 7–10 s, OutputRuntime 228 states to its last break in 1.4 s. Exit 1. Every trace prints in the step table's words, with no "(no row …)" line.

## Each property's result (at a0d02b10)

| Invariant | Result | Finding | Replayed |
|---|---|---|---|
| `DarkBeforeClose` (P1) | BREAKS in 14 steps | FV1 | yes, red |
| `DarkTailOfThree` (P1b) | BREAKS in 14 steps (the same trace); on its own, 17 steps | FV1, FV2 | yes (FV1's replay) |
| `NoLoopCallAfterClose` (P2a) | BREAKS in 10 steps | FV3 | yes, red |
| `NoTailCallAfterClose` (P2b) | BREAKS in 14 steps | FV4 | yes, red |
| `NoStatusAfterClose` (P2c) | BREAKS in 9 steps | FV5 | yes, red |
| `NoCallAfterReopen` (P2d) | BREAKS in 9 steps | FV6 | yes, red |
| `CloseAtMostOnce` (P2e) | holds | | |
| `NothingRunsAfterDrain` (P3a) | BREAKS in 9 steps | FV7 | yes, both variants |
| `NoSessionOpenAfterDrain` (P3b) | BREAKS in 10 steps | FV7 | (the same replay) |

Every trace TLC printed was replayed against the real engine and reproduced. No replay needed a model fix; the model fixes below came from reading traces before replaying them.

## Findings

Each is a bug in the code, reported and not fixed (Q6 A); each wants a tier-2 plan of its own, with its replay as the red-first test (the source is in the appendix). FV1 and FV2 are in the dark tail, which G1 says goes to the owner before a fix is built. Line numbers are at a0d02b10.

Replay command, for all of them (the namespace is the appendix, saved as `fv_replay.clj` under the extra path):

```sh
clojure -Sdeps '{:aliases {:replay {:extra-paths ["/Users/zubair/scratch/fv-p2/replay"] :main-opts ["-m" "fv-replay"]}}}' -M:mac-arm:test:replay p1 loop tail status reopen h1 drain drain-late
```

### FV1: no `[]` before the close after a send that returns past the cutoff (P1)

- **Harm:** Stop closes a projector whose last frame was lit, though the app waited for its thread and the thread ended in time. Over UDP a lost close leaves the DAC drawing that frame after Stop.
- **Trace (14 steps):** the thread opens (1–3); the loop sees `:running?` (4); a lit `:send-frame!` starts and is stuck (5); `stop-all!` sets `:stop-deadline` and CASes `:running?` (6–7); time passes the tail's `cutoff` (deadline less a quarter interval) (8); the send returns (9); the loop sees `:running?` false and goes to `send-dark-tail!` (10); `in-time?` is false at once, so the tail ends with no `[]` and the thread ends (11); the join ends inside the deadline (12); `close!` clears `:session` and `:close!` runs (13–14). The same holds for a slow frame provider: the loop passed `:343` before Stop and the lit send goes out after it.
- **Replay:** 5 fps (cutoff = deadline − 50 ms); the recorder's `:result` fn holds the lit send inside `:send-frame!`; `stop-all!` on `output-lifecycle`; released 24 ms before the deadline:
  ```text
     403 ms 5. SendLit: a lit :send-frame! entered and is stuck
     406 ms 6-7. StopSetsDeadline, StopClearsRunning
    1380 ms 8. PassCutoff: now is 24 ms before the deadline
    1387 ms 10-14. LoopEnds, TailEnds, JoinEnds, CloseClearsSession, DriverClose: the session closed 21 ms before the deadline (the join didn't give up)
    1398 ms calls (session, call, xN): [[0 :open] [0 :lit 3] [0 :close]]
    1401 ms violations: [{:clause :c-13, :call :close, :session 0, :thread "output-close-recording", :what "closed after a lit frame with no dark tail"}]
  ```
- **Fix location (sketch):** `streaming_engine.clj:299-310` (`send-dark-tail!`): `in-time?` (`:302`) ends the tail at the cutoff even when no `[]` has gone and `:session` is still this session; one `[]` while `:session` is still this one, past the cutoff, would keep P1 (the join still runs to the deadline). Its window is a send or frame that ends in the last quarter interval before the deadline: 4 ms at 60 fps, 50 ms at 5 fps.

### FV2: fewer than three `[]` (P1b, reported only)

- **Trace (17 steps, from a scratch query that asks for P1b where the tail sent one `[]`):** … the loop ends and the tail starts in time (9–10); its first `[]` starts (11) and is stuck past the cutoff (12); it returns (13); `in-time?` is false, the tail ends (14); join ends, close (15–17). The 14-step FV1 trace breaks P1b too. A third path: a lit send throws, `:on-error`, the recovery `[]` is stuck past the cutoff (16 steps): P1 holds, P1b breaks.
- **Harm:** one `[]` where the recorder wants three: the DAC is dark after it, so this is the recorder's stricter form, not a harm on stage by the owner's reading (Q2 A). What it does to G1 is below.
- **Fix location:** none in the engine for P1b; if P1 is the promise, the recorder's `no-dark-tail?` (`test/laser_show/output/recording_driver.clj:79-85`) should check P1 (the last send `[]`), not the last three.

### FV3: a lit frame after `:close!` (P2a, H3)

- **Harm:** a frame built before Stop reaches a DAC after its close: its last picture is lit, and an add-on's `:send-frame!` runs on a handle it freed (C-3).
- **Trace (10 steps):** the thread opens (1–3); the loop sees `:running?` true at `:343` and enters the frame provider (4); `stop-all!` sets the deadline and CASes `:running?` (5–6); its join is interrupted (`drain!`'s `shutdownNow`, or with the deadline passed, a provider slower than `STOP_JOIN_MS`) (7); `close!` clears `:session`, `:close!` runs (8–9); the provider returns and `:send-frame!` of the lit frame starts (10). Nothing between `:343` and `:359` reads `:session` or `:running?` again.
- **Replay:** the frame provider waits on a promise; the stopper thread is interrupted 20 ms into its join:
  ```text
     202 ms 4. LoopSeesRunning: the loop passed :343 and is in the frame provider
     236 ms 7. JoinInterrupted
     238 ms 8-9. CloseClearsSession, DriverClose
     539 ms 10. SendLit: the provider returned
     540 ms calls (session, call, xN): [[0 :open] [0 :lit] [0 :close] [0 :lit]]
     541 ms violations: [{:clause :c-3, :call :send, :session 0, :thread "output-streaming-recording", :what "after its :close!"}]
  ```
- **Fix location (sketch):** `streaming_engine.clj:343-359` and `send-frame!` (`:232`). Re-reading `(identical? session @(:session engine))` just before the driver call narrows the window to a check-then-act gap; closing it needs the check and the start of the call to be one step against `close!`'s `reset-vals!` (`:525`) without holding a lock across the call (C-4). The plan for it should decide whether C-3 means "no call starts after `:close!`" or "none is decided after the session was cleared".

### FV4: a tail `[]` after `:close!` (P2b)

- **Trace (14 steps):** … the loop ends and goes to the tail (9); `in-time?` is true (10); the join is interrupted (11); `close!` clears `:session`, `:close!` runs (12–13); `dark-frame!`'s `:send-frame!` of `[]` starts (14). The same with a device-paced driver whose tail `:ready?` is stuck: `[]` follows the close.
- **Harm:** dark, so nothing on stage; an add-on uses a freed handle (C-3).
- **Replay:** `with-redefs-fn` holds `#'se/dark-frame!` at its entry (right after `in-time?`):
  ```text
     306 ms 7-10. StopSetsDeadline, StopClearsRunning, LoopEnds, TailInTime: in-time? was true, dark-frame! not yet run
     307 ms 11. JoinInterrupted
     310 ms 12-13. CloseClearsSession, DriverClose
     611 ms 14. SendDark
     613 ms calls (session, call, xN): [[0 :open] [0 :lit 2] [0 :close] [0 :dark]]
     613 ms violations: [{:clause :c-3, :call :send, :session 0, :thread "output-streaming-recording", :what "after its :close!"}]
  ```
- **Fix location:** `streaming_engine.clj:302-309` and `dark-frame!` (`:286-297`): the same check-then-act as FV3; one fix should cover both.

### FV5: `:status` after `:close!` (P2c, real-peers F1)

- **Trace (9 steps):** `:open` is called and returns; `open-session!` does `reset!` of `:session` (1–2); `stop-all!` sets its deadline (3); `poll-driver-status!` reads `:session` and then `@running?` true (4–5); `stop-all!` CASes `:running?` (6); `open-session!`'s second `@running?` is false, so it CASes `:session` to nil and closes it itself (7); `:close!` (8); `:status` (9). The longer path through Stop's own `close!` breaks it too.
- **Harm:** an add-on's `:status` runs on a handle it freed.
- **Replay:** the streaming thread is held by a validator on the engine's `:stats` atom (its `swap!` between `reset!` of `:session` and the second `@running?`); the status thread (named `output-status`) by `with-redefs-fn` on `driver/with-loader` for that thread only, right before `:status`. Steps 3 and 4–5 commute (neither reads what the other writes), so the replay takes 4–5 first:
  ```text
       2 ms 2. OpenReturns: :session holds it; the thread is held before open-session!'s second @running?
       3 ms 4-5. StatusReadsSession, StatusSeesRunning: held before :status
       6 ms 3, 6. StopSetsDeadline, StopClearsRunning (3 commutes with 4-5: neither reads what the other writes)
       8 ms 7-8. OpenRechecks: @running? false, CAS :session to nil, close-session!; DriverClose
       9 ms violations: [{:clause :c-3, :call :status, :session 0, :thread "output-status", :what "after its :close!"}]
  ```
- **Fix location:** `streaming_engine.clj:559-576` (`poll-driver-status!`), as F1 says.

### FV6: `:status` after a `{:reopen? true}` throw (P2d, F1's C-8 half)

- **Trace (9 steps):** the thread opens and streams (1–4); a lit send (5) throws `{:reopen? true}` with `:running?` true, so `reopen` is set (6); before `drop-session!` clears `:session`, `poll-driver-status!` reads it, sees `:running?` true and calls `:status` (7–9).
- **Harm:** a session the driver declared dead is polled (C-8).
- **Replay:** `with-redefs-fn` holds `#'se/drop-session!` at its entry:
  ```text
     411 ms 5-6. SendLit, SendThrowsReopen: the loop ended; held before drop-session!
     412 ms 7-9. StatusReadsSession, StatusSeesRunning, StatusCall
     527 ms violations: [{:clause :c-8, :call :status, :session 0, :thread "output-status", :what "after its {:reopen? true} error"}]
  ```
- **Fix location:** `streaming_engine.clj:400-402` with `drop-session!` (`:472-477`): `:session` holds the dead session until `drop-session!`'s CAS. Clearing it where the reopen is decided, or one fix with FV5, would cover it.

### FV7: `drain!` returns while an engine runs (P3a, P3b, H5)

- **Harm:** a projector keeps streaming after Quit or `app/stop!`, with no registry entry, so nothing in the app can stop it.
- **Trace (9 steps):** `sync!`'s `closed?` is false (1); `register!` adds the entry (2); `drain!` closes the runtime (3); its waits run out (timeout, `shutdownNow`, `CLOSE_MS`) (4); its `stop-engines!` finds the entry (5–6); `se/stop-all!`'s CAS finds `:running?` false, so nothing stops (7); the lifecycle thread's `se/start!` sets `:running?` and starts the thread (8); `stop-engines!`'s `swap!` keeps the entry, since the engine runs now, and `drain!` returns (9). Then `start-engine!`'s `(when (closed?) (stop-engines! [id]))` stops it (after the return). The second variant, in the model too (a scratch query, `NoUnregisteredEngineRuns`, 9 steps), has `se/start!` after the `swap!` dropped the entry: the recheck then finds no entry and the engine streams on.
- **Replay:** `with-redefs` on `se/start!` holds the lifecycle thread before (and, for the printed trace, after) the real start; on `se/stop-all!` holds the drain thread between `stop-all!`'s return and the `swap!`; `drain! 0` on its own thread:
  ```text
      10 ms 1-2. SyncSeesOpen, RegisterEngine: registry (:rt) ; the lifecycle thread is held before se/start!
     522 ms 5-7. DrainStops, StopEnginesFinds, StopAllCas: stop-all! returned (running? false, so nothing stopped); held before the swap!
     523 ms 8. StartEngine: se/start! returned, running? [true] ; held before ClosedRecheck
     523 ms 9. StopEnginesDissoc: drain! returned; registry (:rt) running? [true]
     933 ms the lifecycle thread's ClosedRecheck then stop-engines! [id]: registry nil running? [false]

  == NothingRunsAfterDrain (the start after drain! returned)
     504 ms 5-7, 9. drain! returned with registry nil
     504 ms 8. StartEngine after drain! returned; running? [true]
    2005 ms 1.5 s later: registry nil running? [true] sends so far 8
  ```
  (In one of two runs of the printed variant the lifecycle thread's late stop, interrupted by `shutdownNow`, closed under the live tail and the recorder flagged C-13: H1 again.)
- **Fix location:** `output_runtime.clj:121-132` (`start-engine!`) with `stop-engines!`' `stopped?` (`:91-93`): the recheck stops by id and finds no entry once `drain!` dropped it; stopping the engine it just started (`se/stop-all! [e]`) when `(closed?)`, or making `register!` and `se/start!` one step under `lock` (`se/start!` never blocks, C-7), would close it. Its window needs the lifecycle thread stalled for `CLOSE_MS` (500 ms) between `register!` and `se/start!`.

## G1's seeds, and its verdict

`OUTPUT_WALK_SEED=19`, `103`, `100`, `141`, each alone, `clj -M:mac-arm:test -n laser-show.backend.output-runtime-walk-test`: all four pass (1 test, 1 assertion, 0 failures; 2.2–4.2 s each), as G1 said. A seed fixes the steps, not their timing, so I printed each seed's steps (`#'walk/next-step` over `Random(seed)`, a scratch namespace) and read them against the model's paths:

- 19 (step 7), 100 (steps 7 and 10), 141 (step 2): `drain!` with `:interrupt :during`. The interrupt ends `drain!`'s `stop-all!` join mid-tail (`JoinInterrupted`), `close!` clears `:session`, the tail's `in-time?` turns false within one 5 ms park, and the thread ends. When it ends before `output-close-<id>` reaches `:close!` (a loaded machine delays the new thread), the recorder sees a dead sender and a lit frame among the last three, and reports C-13.
- 103 (step 8): `drain! 250` 32 ms after a Stop, while the lifecycle thread's `stop-all!` is still joining a 5 fps engine's tail (500 ms): `drain!`'s `shutdownNow` interrupts that join, the same path. Its step 15 (`drain! 250` over a 1,304 ms stuck send at 5 fps, step 14) can also reach FV1 or FV2 under load: a send that returns in the last 550 ms before its stop's deadline.

**Verdict: G1 is H1**, the recorder's stand-in: the doc exempts a stop whose wait was interrupted (C-13), the model agrees (`JoinInterrupted` sets `joinGaveUp`, P1 holds on that path), and the recorder's "the sender thread isn't alive at `:close!`" (`recording_driver.clj:259-261`) misses the exemption whenever the thread ends first. The H1 replay shows it deterministically (the close thread held before `:close!` until the streaming thread ended):

```text
   306 ms TailInTime, SendDark, SendDarkReturns: one [] went
   308 ms JoinInterrupted, CloseClearsSession: output-close-<id> started, held before :close!
   313 ms TailEnds (in-time? false: :session is nil); the streaming thread ended: true
   417 ms calls (session, call, xN): [[0 :open] [0 :lit 2] [0 :dark] [0 :close]]
   418 ms violations: [{:clause :c-13, :call :close, :session 0, :thread "output-close-recording", :what "closed after a lit frame with no dark tail"}]
```

FV1 is a second, rarer cause of the same message, and a real one, so G1's fix plan should fix the stand-in (the walk can watch each engine's `:session` and note whether the streaming thread was alive when `close!` cleared it; the engine's own "closing its session under it" warning marks the same moment) and keep FV1 as its own plan. Neither 200-seed sweep nor a load run was made (lane rule).

## The breaks (§7.5)

Each made uncommitted in this worktree, after the specs were committed: the code change; `clj -M:tlc` (its last line listed the changed file); the model change the step table pointed to; `clj -M:tlc` again; `git restore src .agents`; `clj -M:tlc` once more, which matched the first run step for step every time (`git status` clean). Outputs in `~/scratch/fv-p2/breaks/`.

| Break | Code | Model change | Result (baseline → break) |
|---|---|---|---|
| B1 | `streaming-loop`'s `send-dark-tail!` call (`streaming_engine.clj:403-404`) deleted | `LoopEnds` never goes to the tail | P1 14 → **12 steps**, on a plain Stop with no stuck send; P2b breaks → holds |
| B2 | `close!` calls `close-session!` on `@(:session engine)`, then `reset!`s it (`:525-526`) | `CloseClearsSession` split: `CloseSessionFirst`, then the clear | P2e (`CloseAtMostOnce`) holds → **breaks in 9 steps**: `open-session!`'s CAS still finds the session and closes it again. P2b's shortest trace stays the 14-step one |
| B3 | `stop-all!`'s join and its warning (`:540-544`) deleted | `StopClearsRunning` goes straight to the close; no `Join*` | P1 14 → **9 steps**, P2a 10 → **9 steps**, P2b 14 → 13 |
| B4 | `register!`'s `(when-not (closed?) …)` (`output_runtime.clj:106`) deleted | `RegisterEngine` without its guard | P3a 9 → **7 steps**, a new path (the entry joins after `drain!` looked) |
| B5 | `poll-driver-status!`'s `@running?` (`streaming_engine.clj:568`) deleted | `StatusSeesRunning` without `running` | P2c 9 → 9 steps on **a new path**: the poll reads `:session` after `stop-all!`'s CAS, which at baseline skips |

Every break turned the property its row names red, in fewer steps or on a path the baseline can't take (B5, as §7.5 allowed). B2's row named P2b; P2e is what went red.

## Modelling errors found and fixed

1. **Time passed during straight-line code.** The first runs let `PassCutoff` and `PassDeadline` fire anywhere, so P1's first trace had the deadline pass between `LoopEnds` and the tail's first `in-time?`, a 1 s stall between two instructions that no driver causes. Time now passes only while no thread is mid-way through straight-line code (the skill's "Time:" line lists where), and the trace became the stuck send above.
2. **A stuck `[]` couldn't let time pass.** `SendDark` was one step, so no tail `[]` could be stuck across the cutoff; a scratch query for P1b found only the recovery path. It is now `SendDark` then `SendDarkReturns` / `SendDarkThrows`, and the 17-step tail path appeared. The shown results didn't change.
3. **`Covers:` parsed `§1.7` as a gone file** when written `§1.4, §1.7` (the comma starts an item). Written `§1.4 and §1.7`; the create skill says so.

## Deviations, and why

- **P2 is five invariants, P3 two** (P2a–e, P3a–b in the invariant table): one trace each, so the lit frame after the close (FV3) isn't hidden behind the shorter status trace (FV5), and C-4, which holds, shows separately.
- **The breaks were made in this worktree**, uncommitted and restored with `git restore`, as the brief says, not in `../laser-idn-worktrees/<slug>-breaks` as the create skill said: a lane may not make a worktree. The create and maintain skills now allow both.
- **Replays hold app threads with app-side hooks** the create skill didn't name: the frame provider, a validator on `:stats`, `with-redefs-fn` at the entry of `dark-frame!`, `drop-session!`, `driver/with-loader` (one thread by name), `se/start!` and `se/stop-all!`. The recorder's own hooks only hold a thread inside a driver call. The create skill now says so, and the verify skill lists them.
- **Sync is a0d02b10**, not 6f7df0f4: the src files are the same, but `docs/OUTPUT_DRIVERS.md` got Phase 1's sentence in e7ae1a90, so 6f7df0f4 would list it as changed.
- **Step-table names** follow §7.1 where it named them; `JoinEnds` and `CloseClearsSession` are one row each for both specs, with the same meaning; the runtime's join is `JoinGivesUp` (timeout and interrupt as one).
- No reflection check: nothing under a type-hinted directory changed.

## Tests run

- `clj -M:tlc .agents/skills/verify-output-lifecycle`: exit 1, the results above; the covered-code line `none`.
- Red first: the first `clj -M:tlc` (before `Sync:` and `Covers:` existed) printed "No Sync: line"; with `§1.4, §1.7` it printed `gone: §1.7`; fixed, `none`.
- Breaks B1–B5: each red as tabled, each restored run equal to the first.
- Replays: `p1 loop tail status reopen h1 drain drain-late`, each red as shown (FV1–FV7, H1).
- G1 seeds 19, 103, 100, 141: each passes alone.
- `clj -X:tlc tlc-test/run`: 17 tests, 44 assertions, 0 failures. `clj -M:kondo --lint src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings. `laser-show.docs-test`: 7 tests, 0 failures (red before this note existed: the skill and the doc cite it). `laser-show.comments-test`: 11 tests, 0 failures.
- `deslop`: the branch changes nothing under `src`, `test` or `dev`, so it had nothing to strip; the specs carry no comments and no unused operator but `Spec`, kept as the behaviour formula a statechart run reads.

## Left

- Tier-2 plans for FV1 (the owner first: the dark tail), FV3 with FV4, FV5 with FV6 (with real-peers F1), FV7, and G1's recorder stand-in (with FV2's recorder change, if P1 stays the promise).
- The integrator: the gate for a docs-and-skills diff, and a run of `clj -M:tlc .agents/skills/verify-output-lifecycle` on the merged tree.
- Not covered by the model: two engines under one stop deadline, a GC-length stall between two instructions, park overshoot past the cutoff, `open!` after `drain!` (the skill's "Left out").

## Appendix: the replay namespace (`fv_replay.clj`)

```clojure
(ns fv-replay
  (:require [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-runtime :as rt]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.output.driver :as driver]
            [laser-show.output.recording-driver :as rd]))

(def lit-frame [[0.0 0.0 0.0 0.0 0.0] [0.5 0.5 1.0 1.0 1.0]])

(defn now-ms [t0] (long (/ (- (System/nanoTime) t0) 1e6)))

(defn wait-until [pred ms]
  (let [end (+ (System/currentTimeMillis) ms)]
    (loop []
      (cond (pred) true
            (> (System/currentTimeMillis) end) (throw (ex-info "wait-until timed out" {}))
            :else (do (Thread/sleep 1) (recur))))))

(defn hold [] {:entered (promise) :release (promise) :armed (atom true)})

(defn hold! [h]
  (when (compare-and-set! (:armed h) true false)
    (deliver (:entered h) (System/nanoTime))
    (let [interrupted (atom false)]
      (loop []
        (when (= ::again (try (deref (:release h) 20000 nil) nil
                              (catch InterruptedException _ (reset! interrupted true) ::again)))
          (recur)))
      (when @interrupted (.interrupt (Thread/currentThread))))))

(defn release! [h] (deliver (:release h) true))

(defn entered! [h] (deref (:entered h) 20000 nil))

(defn named-thread [nm f]
  (doto (Thread. ^Runnable f ^String nm) (.setDaemon true) (.start)))

(defn log [t0 & xs] (println (format "%6d ms" (now-ms t0)) (apply str (interpose " " xs))))

(defn closed? [rec] (some #(= :close (first %)) @(:calls rec)))

(defn summary [rec]
  (mapv (fn [c] (into [(:session (meta c))] c)) (remove #(= :status (first %)) @(:calls rec))))

(defn compact [calls]
  (->> calls
       (map (fn [[s call n]] (if (= call :send) [s (if (zero? n) :dark :lit)] [s call])))
       (partition-by identity)
       (mapv (fn [run] (if (next run) (conj (first run) (count run)) (first run))))))

(defn report [t0 rec e]
  (log t0 "calls (session, call, xN):" (pr-str (compact (summary rec))))
  (log t0 "violations:" (pr-str (rd/violations rec)))
  (log t0 "running?" (se/running? e)))

(defn engine [rec provider]
  (se/create-driver-engine (:driver rec) {} provider :id :test/recording :fps 5))

(defn p1-stuck-lit-send []
  (println "\n== DarkBeforeClose / DarkTailOfThree (14 steps): a lit send stuck across the cutoff")
  (let [h (hold)
        armed (atom false)
        rec (rd/recording-driver {:result (fn [frame] (when (and @armed (seq frame)) (hold! h)) nil)})
        e (engine rec (constantly lit-frame))
        t0 (System/nanoTime)
        close-at (atom nil)]
    (se/start! e)
    (wait-until #(<= 2 (count (filter (fn [[c]] (= :send c)) @(:calls rec)))) 5000)
    (log t0 "1-4. OpenSeesRunning, OpenReturns, OpenRechecks, LoopSeesRunning: streaming")
    (reset! armed true)
    (entered! h)
    (log t0 "5. SendLit: a lit :send-frame! entered and is stuck")
    (let [stopper (named-thread "output-lifecycle" #(se/stop-all! [e]))]
      (wait-until #(not (se/running? e)) 2000)
      (log t0 "6-7. StopSetsDeadline, StopClearsRunning")
      (let [deadline (long @(:stop-deadline e))
            cutoff (- deadline (quot (long (* 1e9 (/ 1 5))) 4))
            release-at (+ cutoff (quot (- deadline cutoff) 2))]
        (while (< (System/nanoTime) release-at) (Thread/sleep 1))
        (log t0 "8. PassCutoff: now is" (long (/ (- deadline (System/nanoTime)) 1e6)) "ms before the deadline")
        (add-watch (:session e) ::close (fn [_ _ old new] (when (and old (nil? new)) (reset! close-at (System/nanoTime)))))
        (release! h)
        (log t0 "9. SendReturns")
        (.join stopper 3000)
        (log t0 "10-14. LoopEnds, TailEnds, JoinEnds, CloseClearsSession, DriverClose: the session closed"
             (long (/ (- deadline (long @close-at)) 1e6)) "ms before the deadline (the join didn't give up)")
        (report t0 rec e)))))

(defn p2-loop-send-after-close []
  (println "\n== NoLoopCallAfterClose (10 steps): the frame provider holds the loop past :343, the join is interrupted")
  (let [h (hold)
        armed (atom false)
        rec (rd/recording-driver {})
        e (engine rec (fn [] (when @armed (hold! h)) lit-frame))
        t0 (System/nanoTime)]
    (se/start! e)
    (wait-until #(<= 2 (count @(:calls rec))) 5000)
    (log t0 "1-3. OpenSeesRunning, OpenReturns, OpenRechecks")
    (reset! armed true)
    (entered! h)
    (log t0 "4. LoopSeesRunning: the loop passed :343 and is in the frame provider")
    (let [stopper (named-thread "output-lifecycle" #(se/stop-all! [e]))]
      (wait-until #(not (se/running? e)) 2000)
      (log t0 "5-6. StopSetsDeadline, StopClearsRunning")
      (Thread/sleep 20)
      (.interrupt stopper)
      (log t0 "7. JoinInterrupted")
      (wait-until #(closed? rec) 2000)
      (log t0 "8-9. CloseClearsSession, DriverClose")
      (release! h)
      (Thread/sleep 300)
      (log t0 "10. SendLit: the provider returned")
      (report t0 rec e))))

(defn p2-tail-send-after-close []
  (println "\n== NoTailCallAfterClose (14 steps): held between the tail's in-time? and its send, the join is interrupted")
  (let [h (hold)
        rec (rd/recording-driver {})
        e (engine rec (constantly lit-frame))
        dark-frame! @#'se/dark-frame!
        t0 (System/nanoTime)]
    (with-redefs-fn {#'se/dark-frame! (fn [& args] (hold! h) (apply dark-frame! args))}
      (fn []
        (se/start! e)
        (wait-until #(<= 2 (count (filter (fn [[c]] (= :send c)) @(:calls rec)))) 5000)
        (log t0 "1-6. open, LoopSeesRunning, SendLit, SendReturns")
        (let [stopper (named-thread "output-lifecycle" #(se/stop-all! [e]))]
          (entered! h)
          (log t0 "7-10. StopSetsDeadline, StopClearsRunning, LoopEnds, TailInTime: in-time? was true, dark-frame! not yet run")
          (.interrupt stopper)
          (log t0 "11. JoinInterrupted")
          (wait-until #(closed? rec) 2000)
          (log t0 "12-13. CloseClearsSession, DriverClose")
          (release! h)
          (Thread/sleep 300)
          (log t0 "14. SendDark")
          (report t0 rec e))))))

(defn status-thread-hold [h]
  (let [with-loader driver/with-loader]
    (fn [d f]
      (when (= "output-status" (.getName (Thread/currentThread))) (hold! h))
      (with-loader d f))))

(defn p2-status-after-close []
  (println "\n== NoStatusAfterClose (9 steps): :open returns, status reads the session, Stop, the thread closes it itself")
  (let [h-open (hold)
        h-status (hold)
        h-stream (hold)
        rec (rd/recording-driver {:on-open (fn [_ _ _] (hold! h-open)) :status (fn [_] {:level :ok})})
        e (engine rec (constantly lit-frame))
        t0 (System/nanoTime)
        stream-thread (atom nil)]
    (set-validator! (:stats e) (fn [s]
                                 (when (and (identical? @stream-thread (Thread/currentThread))
                                            (:last-attempt-ns s) @(:session e))
                                   (hold! h-stream))
                                 true))
    (with-redefs-fn {#'driver/with-loader (status-thread-hold h-status)}
      (fn []
        (se/start! e)
        (reset! stream-thread @(:thread e))
        (entered! h-open)
        (log t0 "1. OpenSeesRunning: :open entered")
        (release! h-open)
        (entered! h-stream)
        (log t0 "2. OpenReturns: :session holds it; the thread is held before open-session!'s second @running?")
        (let [status (named-thread "output-status" #(se/poll-driver-status! e))]
          (entered! h-status)
          (log t0 "4-5. StatusReadsSession, StatusSeesRunning: held before :status")
          (let [stopper (named-thread "output-lifecycle" #(se/stop-all! [e]))]
            (wait-until #(not (se/running? e)) 2000)
            (log t0 "3, 6. StopSetsDeadline, StopClearsRunning (3 commutes with 4-5: neither reads what the other writes)")
            (release! h-stream)
            (wait-until #(closed? rec) 2000)
            (log t0 "7-8. OpenRechecks: @running? false, CAS :session to nil, close-session!; DriverClose")
            (release! h-status)
            (.join status 2000)
            (.join stopper 3000)
            (log t0 "9. StatusCall")
            (report t0 rec e)))))))

(defn p2-status-after-reopen []
  (println "\n== NoCallAfterReopen (9 steps): a {:reopen? true} throw, then :status before drop-session!")
  (let [h-drop (hold)
        h-status (hold)
        armed (atom false)
        rec (rd/recording-driver {:fail-send? (fn [_] (when @armed (reset! armed false) {:reopen? true}))
                                  :status (fn [_] {:level :ok})})
        e (engine rec (constantly lit-frame))
        drop-session! @#'se/drop-session!
        t0 (System/nanoTime)]
    (with-redefs-fn {#'se/drop-session! (fn [& args] (hold! h-drop) (apply drop-session! args))}
      (fn []
        (se/start! e)
        (wait-until #(<= 2 (count (filter (fn [[c]] (= :send c)) @(:calls rec)))) 5000)
        (log t0 "1-4. OpenSeesRunning, OpenReturns, OpenRechecks, LoopSeesRunning")
        (reset! armed true)
        (entered! h-drop)
        (log t0 "5-6. SendLit, SendThrowsReopen: the loop ended; held before drop-session!")
        (let [status (named-thread "output-status" #(se/poll-driver-status! e))]
          (.join status 2000)
          (log t0 "7-9. StatusReadsSession, StatusSeesRunning, StatusCall")
          (release! h-drop)
          (Thread/sleep 100)
          (se/stop-all! [e])
          (report t0 rec e))))))

(defn p3-drain-returns-with-engine-running [variant]
  (println (str "\n== NothingRunsAfterDrain (" (if (= variant :printed) "9 steps, as printed" "the start after drain! returned") ")"))
  (let [h-start (hold)
        h-started (hold)
        h-dissoc (hold)
        rec (rd/recording-driver {:id :test/rt})
        start! se/start!
        stop-all! se/stop-all!
        t0 (System/nanoTime)
        engines (atom [])]
    (driver/register! (:driver rec))
    (rt/open!)
    (with-redefs [me/create-engine-for-projector (fn [id _]
                                                   (let [e (se/create-driver-engine (:driver rec) {} (constantly lit-frame) :id id :fps 5)]
                                                     (swap! engines conj e)
                                                     e))
                  se/start! (fn [e] (hold! h-start) (let [r (start! e)] (when (= variant :printed) (hold! h-started)) r))
                  se/stop-all! (fn [es]
                                 (let [r (stop-all! es)]
                                   (when (and (= variant :printed) (= "drainer" (.getName (Thread/currentThread))))
                                     (hold! h-dissoc))
                                   r))]
      (rt/submit-sync! {:rt {:name "RT" :driver :test/rt :driver-config {} :enabled? true}})
      (entered! h-start)
      (log t0 "1-2. SyncSeesOpen, RegisterEngine: registry" (pr-str (keys (rt/registry))) "; the lifecycle thread is held before se/start!")
      (let [returned (promise)
            drainer (named-thread "drainer" #(do (rt/drain! 0) (deliver returned (System/nanoTime))))]
        (log t0 "3-4. DrainCloses, DrainWaitGivesUp: drain! 0 ms (its waits end, 0 ms then CLOSE_MS)")
        (if (= variant :printed)
          (do (entered! h-dissoc)
              (log t0 "5-7. DrainStops, StopEnginesFinds, StopAllCas: stop-all! returned" "(running? false, so nothing stopped); held before the swap!")
              (release! h-start)
              (entered! h-started)
              (log t0 "8. StartEngine: se/start! returned, running?" (pr-str (mapv se/running? @engines)) "; held before ClosedRecheck")
              (release! h-dissoc)
              (deref returned 5000 nil)
              (log t0 "9. StopEnginesDissoc: drain! returned; registry" (pr-str (keys (rt/registry)))
                   "running?" (pr-str (mapv se/running? @engines)))
              (Thread/sleep 300)
              (log t0 "after: sends so far" (count (filter #(= :send (first %)) @(:calls rec))))
              (release! h-started)
              (Thread/sleep 100)
              (log t0 "the lifecycle thread's ClosedRecheck then stop-engines! [id]: registry" (pr-str (keys (rt/registry)))
                   "running?" (pr-str (mapv se/running? @engines))))
          (do (deref returned 5000 nil)
              (log t0 "5-7, 9. drain! returned with registry" (pr-str (keys (rt/registry))))
              (release! h-start)
              (wait-until #(some se/running? @engines) 2000)
              (log t0 "8. StartEngine after drain! returned; running?" (pr-str (mapv se/running? @engines)))))
        (Thread/sleep 1500)
        (log t0 "1.5 s later: registry" (pr-str (keys (rt/registry))) "running?" (pr-str (mapv se/running? @engines))
             "sends so far" (count (filter #(= :send (first %)) @(:calls rec))))
        (run! #(stop-all! [%]) @engines)
        (rt/open!)
        (driver/unregister! :test/rt)
        (report t0 rec (first @engines))))))

(defn h1-recorder-stand-in []
  (println "\n== H1 (G1): the join is interrupted mid-tail; the thread ends before output-close-<id> reaches :close!")
  (let [h-close (hold)
        rec (rd/recording-driver {})
        e (engine rec (constantly lit-frame))
        with-loader driver/with-loader
        t0 (System/nanoTime)]
    (with-redefs-fn {#'driver/with-loader (fn [d f]
                                            (when (.startsWith (.getName (Thread/currentThread)) "output-close-") (hold! h-close))
                                            (with-loader d f))}
      (fn []
        (se/start! e)
        (wait-until #(<= 2 (count (filter (fn [[c]] (= :send c)) @(:calls rec)))) 5000)
        (let [thread ^Thread @(:thread e)
              stopper (named-thread "output-lifecycle" #(se/stop-all! [e]))]
          (log t0 "LoopSeesRunning, SendLit, SendReturns; StopSetsDeadline, StopClearsRunning, LoopEnds")
          (wait-until #(some (fn [[c n]] (and (= :send c) (zero? n))) @(:calls rec)) 2000)
          (log t0 "TailInTime, SendDark, SendDarkReturns: one [] went")
          (.interrupt stopper)
          (entered! h-close)
          (log t0 "JoinInterrupted, CloseClearsSession: output-close-<id> started, held before :close!")
          (.join thread 2000)
          (log t0 "TailEnds (in-time? false: :session is nil); the streaming thread ended:" (not (.isAlive thread)))
          (release! h-close)
          (Thread/sleep 100)
          (log t0 "DriverClose")
          (report t0 rec e))))))

(defn -main [& which]
  (doseq [w (or (seq which) ["p1" "loop" "tail" "status" "reopen"])]
    (case w
      "p1" (p1-stuck-lit-send)
      "loop" (p2-loop-send-after-close)
      "tail" (p2-tail-send-after-close)
      "status" (p2-status-after-close)
      "reopen" (p2-status-after-reopen)
      "h1" (h1-recorder-stand-in)
      "drain" (p3-drain-returns-with-engine-running :printed)
      "drain-late" (p3-drain-returns-with-engine-running :late)))
  (shutdown-agents)
  (System/exit 0))
```
