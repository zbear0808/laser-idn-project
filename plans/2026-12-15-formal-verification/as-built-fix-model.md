# Formal verification, fix round: the output-lifecycle model, as built

**Branch:** `formal-verification/fix-model`, from `formal-verification/integration` at 9f2340ee. Not merged, not pushed. No `src/` or `test/` file changed. The other fix lane owns `scripts/tlc.clj`; until it merges, the runner here prints no trace ids and no `as recorded`, so every id below was computed by hand the contract's way (`printf '%s' "<names joined by one space>" | shasum -a 256 | cut -c1-8`, over TLC's trace as the runner printed it) and two were checked by hand against the printed trace (P1's d6e80dfb, P2d's 0e7ba87a).

## Commits

| Commit | Subject |
|---|---|
| 18ab1882 | fix(verify): OutputEngine's :ready? throw, C-13's own exemptions, a tail send's reopen, and P1 by path |
| 527d3936 | fix(verify): OutputRuntime's time rule, and drain!'s shutdownNow |
| 9db25de0 | feat(verify): the output lifecycle's replays, one namespace per finding, beside the models |
| afdd475f | docs(verify): the invariant table records each result, the step table names every fn in full, and the replays |
| ef36d6e4 | docs: FORMAL_VERIFICATION's output-lifecycle section, today's findings and the triggers rerun against the fixed model |
| d45d0d68 | plan: as-built-p2's FV2 is model-only there, G1 most likely H1 (not shown), the replays moved to the skill |
| e6e0a5ff | docs(verify): verify-output-lifecycle's sync at 9f2340ee |
| 6fb58e1e | refactor: deslop formal-verification/fix-model (replays.support/clock, a pass-through to System/nanoTime) |
| (last) | plan: formal verification fix round, the model, as built |

## What changed, by review item

- **R1 (review-model).** `LoopReadyThrows` (a loop `:ready?` that throws, plain or `{:reopen? true}`; `streaming_engine.clj:346`, `:370`, `:374-375`): `lastThrew` is now `"no"`, `"send"` or `"ready"`, and `:403` skips the tail on either throw. FV8 (R1a, the paced tail) and FV9 (R1b) are findings with replays. The "Left out" line about `:ready?` throwing now says only `:open` throwing and the tail's `:ready?` throwing are out, and which fix needs the second.
- **R2.** `OutputRuntime` gets the engine's time rule: `drain!`'s waits run out only while the lifecycle thread is idle or waits (`join-within`, or `close-session!`'s wait, split out as `CloseWaitEnds`), except the first wait of `drain! 0` or an interrupted caller (`firstWaitEnds`, chosen in `Init`). A give-up is `shutdownNow`: `interrupted` turns on, and from then the lifecycle thread's waits end at once, so the second wait always sees it idle. **P3a and P3b now hold**, so FV7 is not a model finding: it needs the lifecycle thread stalled between `register!` and `start!`'s `reset!` of `:running?` through both waits (the skill says which stall: not a driver, not one GC pause; the OS not scheduling that thread, about 10 ms in the walk's `drain! 0 :interrupt :during`, 2.5 s in the app). Its replay holds the thread there, which is that stall.
- **R3.** P1's antecedent is C-13's text: `stopClosed`, the close ran, the join didn't give up, a frame was sent, no `{:reopen? true}`, no tail send threw (`tailThrew`). The old `~threw[s]` (the last send threw, anywhere) is gone. P1 now breaks first on FV10, a loop send that throws after the CAS (12 steps), which the code and the recorder (`send-threw?`) both skip; see the owner question.
- **review-quality #10 (C-8).** `SendDarkThrows` throws plain or `{:reopen? true}`; the latter marks `reopened`, so a pending poll's `StatusCall` trips `NoCallAfterReopen`.
- **P1 by path.** P1's shortest trace hides the rest (R1), so four more invariants check P1 on each path, partitioned by a history variable `tailFate` set at `LoopEnds` and `TailInTime`: `DarkAfterLateFrame` (FV1), `DarkAfterPacedTail` (FV8), `DarkAfterReadyThrew` (FV9), `DarkAfterSendThrew` (FV10). Each is P1 restricted to one path; P1 holds exactly when all four do. A fix to one finding flips its own row.
- **R4, R5, R6.** Not modelled; each under "Left out" with the fix that needs it (R4 the call split for FV3/FV4 and FV5/FV6's fixes; R5 a second Stop for FV1's; R6 C-10 unchecked and P2c weaker than C-9).
- **review-quality #8.** Every step-table row names each fn fully qualified; `laser-show.docs-test` resolves them (the step table now has 52 rows).
- **review-quality #9.** The doc's flag example reads the flag in an action of its own.
- **review-quality #10 (links), #11.** The replays live in `.agents/skills/verify-output-lifecycle/replays/`; the skill and the doc point there; `as-built-p2.md` keeps a pointer and its FV2 and G1 lines are corrected.
- **Recorded cells.** The invariant table has `| Invariant | Property | Recorded | Says | Finding, and the harm on stage |`; the "Result at sync" table is gone. Sync moved to 9f2340ee in a commit of its own (src unchanged from 6f7df0f4, `docs/OUTPUT_DRIVERS.md` from a0d02b10).

## Results (`clj -M:tlc .agents/skills/verify-output-lifecycle`, exit 1, about 30 s; OutputEngine 396,549 states, OutputRuntime 644)

| Invariant | Before (a0d02b10's model) | Now | Finding |
|---|---|---|---|
| `DarkBeforeClose` (P1) | 14 steps, 450cac26 | 12 steps, d6e80dfb | FV10's path is the shortest |
| `DarkTailOfThree` (P1b) | 14, 450cac26 | 12, d6e80dfb | FV10's trace; FV2 longer |
| `DarkAfterLateFrame` | (new) | 14, 450cac26 | FV1, the old P1 trace |
| `DarkAfterPacedTail` | (new) | 17, 2fcb4df7 | FV8 |
| `DarkAfterReadyThrew` | (new) | 15, 8d26be33 | FV9 |
| `DarkAfterSendThrew` | (new) | 12, d6e80dfb | FV10 |
| `NoLoopCallAfterClose` (P2a) | 10, f67ffa53 | 10, f67ffa53 | FV3 |
| `NoTailCallAfterClose` (P2b) | 14, 7f485a30 | 14, 7f485a30 | FV4 |
| `NoStatusAfterClose` (P2c) | 9, 4ff474b8 | 9, 4ff474b8 | FV5 |
| `NoCallAfterReopen` (P2d) | 9, 42626563 | 8, 0e7ba87a | FV6, now by a `:ready?`'s reopen throw |
| `CloseAtMostOnce` (P2e) | holds | holds | |
| `NothingRunsAfterDrain` (P3a) | 9, 6dad5881 | holds | FV7 needs a stall |
| `NoSessionOpenAfterDrain` (P3b) | 10, 4d825e2f | holds | |

## Red first, and the checks that can still fail

- The engine model before the change (a0d02b10's, copied to `~/scratch/fv-fix/base`) reached FV8's break but never showed it (P1's shortest trace hid it), couldn't reach FV9's (no `:ready?` throw), and called FV10's exempt (`~threw[s]`). After 18ab1882 the four path invariants are red (14, 17, 15, 12 steps), as each replay is.
- The runtime: with the old rule restored (`LifecycleWaits == TRUE`, a stall anywhere) P3a breaks in 10 steps, P3b in 11; without `stop-lifecycle!`'s second wait (the first give-up goes straight to the stop) P3a breaks in 9, P3b in 10. So P3's hold is the time rule's, and the model still sees FV7 when a stall is let in.
- The P2 breaks B1–B5 rerun against today's model (model halves only, in `~/scratch/fv-fix/brk/`; the code halves and the runner's stale line were shown in Phase 2): B1 (no tail) `DarkAfterLateFrame` 14 → 12 (91577455), P2b and `DarkAfterPacedTail` → hold; B2 (close before clear) P2e holds → 9 steps (8784f179); B3 (no join) P1 12 → 9, P2a 10 → 9, P2b 14 → 13; B4 (no `register!` guard) **holds → holds**: `drain!` waits for the lifecycle thread, whose own closed recheck stops the engine, so the guard matters only under FV7's stall (the doc says so); B5 (no `@running?` in the poll) P2c 9 → 9 on a new path, 2a1cc238.

## The replays (each run, all red as their finding says)

```sh
clojure -Sdeps '{:aliases {:replay {:extra-paths [".agents/skills/verify-output-lifecycle"] :main-opts ["-m" "replays.run"]}}}' -M:mac-arm:test:replay
```

Exit 0, about 17 s, on the owner's Mac (Apple silicon), after the deslop commit:

```text
== FV1, DarkAfterLateFrame (14 steps): a lit send stuck across the cutoff, released before the deadline
   203 ms 1-4. OpenSeesRunning, OpenReturns, OpenRechecks, LoopSeesRunning: streaming
   403 ms 5. SendLit: a lit :send-frame! entered and is stuck
   406 ms 6-7. StopSetsDeadline, StopClearsRunning
  1380 ms 8. PassCutoff: now is 24 ms before the deadline
  1381 ms 9. SendReturns
  1384 ms 10-14. LoopEnds, TailEnds, JoinEnds, CloseClearsSession, DriverClose: the session closed 22 ms before the deadline (the join didn't give up)
  1389 ms calls (session, call, xN): [[0 :open] [0 :lit 3] [0 :close]]
  1391 ms violations: [{:clause :c-13, :call :close, :session 0, :thread "output-close-recording", :what "closed after a lit frame with no dark tail"}]
  1391 ms running? false
== FV2, DarkTailOfThree (17 steps): the tail's first [] stuck across the cutoff
   202 ms 1-7. open, LoopSeesRunning, SendLit, SendReturns
   303 ms 8-11. StopSetsDeadline, StopClearsRunning, LoopEnds, TailInTime, SendDark: the first [] entered and is stuck
  1164 ms 12. PassCutoff: now is 38 ms before the deadline
  1165 ms 13-17. SendDarkReturns, TailEnds (in-time? false), JoinEnds, CloseClearsSession, DriverClose
  1165 ms calls (session, call, xN): [[0 :open] [0 :lit 2] [0 :dark] [0 :close]]
  1165 ms violations: [{:clause :c-13, :call :close, :session 0, :thread "output-close-recording", :what "closed after a lit frame with no dark tail"}]
  1165 ms running? false
== FV3, NoLoopCallAfterClose (10 steps): the frame provider holds the loop past :343, the join is interrupted
     0 ms 1-3. OpenSeesRunning, OpenReturns, OpenRechecks
   201 ms 4. LoopSeesRunning: the loop passed :343 and is in the frame provider
   201 ms 5-6. StopSetsDeadline, StopClearsRunning
   230 ms 7. JoinInterrupted
   232 ms 8-9. CloseClearsSession, DriverClose
   542 ms 10. SendLit: the provider returned
   542 ms calls (session, call, xN): [[0 :open] [0 :lit] [0 :close] [0 :lit]]
   543 ms violations: [{:clause :c-3, :call :send, :session 0, :thread "output-streaming-recording", :what "after its :close!"}]
   543 ms running? false
== FV3 by timeout, no interrupt: the frame provider takes 1.3 s, longer than STOP_JOIN_MS
    88 ms 4. LoopSeesRunning: the provider is in its 1.3 s call; Stop
  1088 ms StopSetsDeadline, StopClearsRunning, PassCutoff, PassDeadline, JoinTimesOut, CloseClearsSession, DriverClose: stop-all! returned
  1699 ms SendLit: the provider returned
  1699 ms calls (session, call, xN): [[0 :open] [0 :lit 3] [0 :close] [0 :lit]]
  1699 ms violations: [{:clause :c-3, :call :send, :session 0, :thread "output-streaming-recording", :what "after its :close!"}]
  1699 ms running? false
== FV4, NoTailCallAfterClose (14 steps): held between the tail's in-time? and its send, the join is interrupted
   202 ms 1-6. open, LoopSeesRunning, SendLit, SendReturns
   304 ms 7-10. StopSetsDeadline, StopClearsRunning, LoopEnds, TailInTime: in-time? was true, dark-frame! not yet run
   304 ms 11. JoinInterrupted
   306 ms 12-13. CloseClearsSession, DriverClose
   617 ms 14. SendDark
   617 ms calls (session, call, xN): [[0 :open] [0 :lit 2] [0 :close] [0 :dark]]
   618 ms violations: [{:clause :c-3, :call :send, :session 0, :thread "output-streaming-recording", :what "after its :close!"}]
   618 ms running? false
== FV5, NoStatusAfterClose (9 steps): :open returns, status reads the session, Stop, the thread closes it itself
     1 ms 1. OpenSeesRunning: :open entered
     1 ms 2. OpenReturns: :session holds it; the thread is held before open-session!'s second @running?
     2 ms 4-5. StatusReadsSession, StatusSeesRunning: held before :status
     3 ms 3, 6. StopSetsDeadline, StopClearsRunning (3 commutes with 4-5: neither reads what the other writes)
     4 ms 7-8. OpenRechecks: @running? false, CAS :session to nil, close-session!; DriverClose
     5 ms 9. StatusCall
     6 ms calls (session, call, xN): [[0 :open] [0 :close]]
     6 ms violations: [{:clause :c-3, :call :status, :session 0, :thread "output-status", :what "after its :close!"}]
     6 ms running? false
== FV6, NoCallAfterReopen (8 steps): a device-paced :ready? throws {:reopen? true}, then :status before drop-session!
   208 ms 1-4. OpenSeesRunning, OpenReturns, OpenRechecks, LoopSeesRunning
   409 ms 5. LoopReadyThrows {:reopen? true}: the loop ended; held before drop-session!
   413 ms StatusReadsSession, StatusSeesRunning, StatusCall
   523 ms calls (session, call, xN): [[0 :open] [0 :lit 2] [0 :close]]
   523 ms violations: [{:clause :c-8, :call :status, :session 0, :thread "output-status", :what "after its {:reopen? true} error"}]
   523 ms running? false
== FV6 by :send-frame! (9 steps): a send throws {:reopen? true}, then :status before drop-session!
   201 ms 1-4. OpenSeesRunning, OpenReturns, OpenRechecks, LoopSeesRunning
   401 ms 5-6. SendLit, SendThrowsReopen: the loop ended; held before drop-session!
   402 ms StatusReadsSession, StatusSeesRunning, StatusCall
   513 ms calls (session, call, xN): [[0 :open] [0 :lit 3] [0 :close]]
   513 ms violations: [{:clause :c-8, :call :status, :session 0, :thread "output-status", :what "after its {:reopen? true} error"}]
   513 ms running? false
== FV7, NothingRunsAfterDrain (se/start! before drain!'s swap!): the lifecycle thread held before se/start! through drain! 0
     5 ms SyncSeesOpen, RegisterEngine: registry (:rt) ; the lifecycle thread is held before se/start!
    15 ms DrainCloses, DrainWaitGivesUp twice: drain! 0 (0 ms, then CLOSE_MS: the stall)
   528 ms DrainStops, StopEnginesFinds, StopAllCas: stop-all! returned (running? false, so nothing stopped); held before the swap!
   528 ms StartEngine: se/start! returned, running? [true] ; held before ClosedRecheck
   529 ms StopEnginesDissoc: drain! returned; registry (:rt) running? [true]
   840 ms after: sends so far 2
   951 ms the lifecycle thread's ClosedRecheck then stop-engines! [id]: registry nil running? [false]
  2455 ms 1.5 s later: registry nil running? [false] sends so far 2
  2455 ms calls (session, call, xN): [[0 :open] [0 :lit 2] [0 :close]]
  2455 ms violations: []
  2455 ms running? false
== FV7, NothingRunsAfterDrain (se/start! after drain! returned): the lifecycle thread held before se/start! through drain! 0
     0 ms SyncSeesOpen, RegisterEngine: registry (:rt) ; the lifecycle thread is held before se/start!
     0 ms DrainCloses, DrainWaitGivesUp twice: drain! 0 (0 ms, then CLOSE_MS: the stall)
   511 ms DrainStops … StopEnginesDissoc: drain! returned with registry nil
   511 ms StartEngine after drain! returned; running? [true]
  2021 ms 1.5 s later: registry nil running? [true] sends so far 8
  2425 ms calls (session, call, xN): [[0 :open] [0 :lit 8] [0 :dark 3] [0 :close]]
  2425 ms violations: []
  2425 ms running? false
== FV8, DarkAfterPacedTail (17 steps): a paced driver's :ready? turns false before a plain stop-all!
    35 ms 1-7. open, LoopSeesRunning, LoopReady, SendLit, SendReturns: lit frames; now :ready? says no
    94 ms 8-17. Stop, LoopEnds, TailInTime, DarkReady false, TailEnds, JoinEnds, CloseClearsSession, DriverClose; the thread alive at close: false
    94 ms calls (session, call, xN): [[0 :open] [0 :lit 3] [0 :close]]
    94 ms violations: [{:clause :c-13, :call :close, :session 0, :thread "output-close-recording", :what "closed after a lit frame with no dark tail"}]
    95 ms running? false
== FV9, DarkAfterReadyThrew (15 steps): a paced :ready? held across Stop's CAS, then it throws
    50 ms 1-8. open, LoopReady, SendLit, SendReturns, LoopSeesRunning: :ready? entered and is held
    51 ms 9-10. StopSetsDeadline, StopClearsRunning
    51 ms 11-15. LoopReadyThrows, LoopEnds (last-threw: no tail), JoinEnds, CloseClearsSession, DriverClose
    52 ms calls (session, call, xN): [[0 :open] [0 :lit 3] [0 :close]]
    52 ms violations: [{:clause :c-13, :call :close, :session 0, :thread "output-close-recording", :what "closed after a lit frame with no dark tail"}]
    52 ms running? false
== FV10, DarkAfterSendThrew (12 steps): a lit send held across Stop's CAS, then it throws
   401 ms 1-5. OpenSeesRunning, OpenReturns, OpenRechecks, LoopSeesRunning, SendLit: held in :send-frame!
   403 ms 6-7. StopSetsDeadline, StopClearsRunning
   409 ms 8-12. SendThrows, LoopEnds (last-threw: no tail), JoinEnds, CloseClearsSession, DriverClose
   410 ms calls (session, call, xN): [[0 :open] [0 :lit 3] [0 :close]]
   410 ms violations: []
   410 ms running? false
   410 ms C-13 as written: closed after a lit frame with no [] (a loop send threw, not a tail send)
== H1 (G1): the join is interrupted mid-tail; the thread ends before output-close-<id> reaches :close!
   202 ms LoopSeesRunning, SendLit, SendReturns; StopSetsDeadline, StopClearsRunning, LoopEnds
   303 ms TailInTime, SendDark, SendDarkReturns: one [] went
   305 ms JoinInterrupted, CloseClearsSession: output-close-<id> started, held before :close!
   311 ms TailEnds (in-time? false: :session is nil); the streaming thread ended: true
   412 ms DriverClose
   412 ms calls (session, call, xN): [[0 :open] [0 :lit 2] [0 :dark] [0 :close]]
   413 ms violations: [{:clause :c-13, :call :close, :session 0, :thread "output-close-recording", :what "closed after a lit frame with no dark tail"}]
   413 ms running? false
```

## Deviations, and why

- **Four path invariants beside P1.** Not asked for by name; without them TLC shows only P1's shortest trace (now FV10), and FV1, FV8 and FV9 would have no Recorded cell, so their fixes couldn't show in the run. Each is P1 restricted to a path, never wider than P1.
- **FV7 is kept as a finding, outside the model**, not dropped: it needs a stall the OS can cause on a loaded machine (10 ms in the walk), not one the code can't have. P3a's Recorded cell is `holds`.
- **The replays' classpath root is the skill folder** (`replays.run` and friends), run with `-Sdeps` (I don't own `deps.edn`). CI's kondo doesn't lint `.agents/`, so they were linted on their own (`clj -M:kondo --lint .agents/skills/verify-output-lifecycle/replays --fail-level warning`, 0/0); `laser-show.comments-test` covers them (`.agents/skills` is in its roots). They park with `LockSupport` (kondo bans `Thread/sleep` outside `test/`).
- **New replays** beyond the old appendix: fv2 (FV2's own), fv3-timeout (FV3 by a 1.3 s provider, no interrupt, from the review), fv6 (the model's new 8-step `:ready?` trace; fv6-send keeps the old one), fv8, fv9 (from the review's scratch), fv10.
- **FV10's replay prints C-13's text beside the recorder's verdict**, since the recorder exempts it (`violations: []`).

## Tests run

- `clj -M:tlc .agents/skills/verify-output-lifecycle`: exit 1, the table above; `Covered code changed since sync 9f2340ee: none`. No "(no row in the step table …)" line.
- The replays: above.
- `clj -M:kondo --lint src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings. The replays alone: 0/0, and 0/0 with `:unused-binding` on.
- `clj -M:mac-arm:test -n laser-show.docs-test`: 7 tests, 12 assertions, 0 failures. `-n laser-show.comments-test`: 11 tests, 102 assertions, 0 failures.
- Not run (lane rule): the unit and UI suites, the walk sweep, `tlc-test/run` (the runner isn't this lane's).

## Left

- The owner: FV10 (and with it P1's wording): widen C-13's text to "after a send that throws", or send the dark tail after a loop send (or `:ready?`) that throws once Stop has cleared `:running?`. FV1, FV8 and FV9 are dark-tail fixes too (AGENTS.md § Safety Stage asks first).
- The integrator: merge with the runner lane; then `clj -M:tlc` should print the trace ids above and exit 1 with every row `as recorded`. A mismatch is exit 3: compare with the table above.
- Tier-2 plans, each starting from its replay: FV1, FV8, FV9, FV10 (the dark tail), FV3 with FV4, FV5 with FV6, FV7 (cheap), G1's recorder stand-in.
