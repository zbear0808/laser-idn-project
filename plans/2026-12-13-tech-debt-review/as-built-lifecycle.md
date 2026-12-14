# As built: lane lifecycle (05 #5, survey-followups item 8)

Branch `tech-debt/lifecycle`, base `b151dc39`. Nothing touches the safety stage.

## Commits

- `67d3262f` test(output): the walk samples the status every millisecond (inv 9)
- `e14f19f2` fix(output): a stopping engine's ended thread isn't "The streaming thread ended"
- `67a4c8ad` test(output): failing-open-is-reported-and-retried-test runs in the unit suite again
- `64de50ce` refactor: deslop tech-debt/lifecycle (the two docstrings back under comments-test's line limit)
- `d0c9d961` docs(plans): survey-followups item 8 done

## The cause

Neither suspect. The full log of run 47991475791 (artifact `unit-test-results`) shows `[:engine :flaky]` reported at 05:06:31.459 and kept until "recovered after 2 failures" at 33.460. There was one engine, it never stopped, and no `forget!` or `clear!` ran. The wait returned at 31.460, about 3 ms into the test, on "The streaming thread ended".

At `70bfeb4e` the status read the thread twice: `(.isAlive t)` was false while the thread was NEW, `.start` ran, then `(.getState t)` was RUNNABLE, not NEW, so the status said "ended". `b38b62b9` (2026-12-08 16:20, "thread-state reads getState once") fixed it as a review nit, the day after the test got its `^:timing` tag. All seven failing runs (47282805385 … 47991475791) predate it. With the tag on, CI never ran the test again, so nobody saw that it was fixed.

The reproduction was in a test-classpath REPL, with `worker/daemon-thread` swapped for a Thread whose `start` parks 5 ms first:
- the two-read `thread-state`, with 2 ms between the reads: 7 of 10 red, with CI's exact message;
- HEAD's single read, with the same delays: 10 of 10 green, then 30 of 30 (15 runs alone and 15 after `drain-interrupted-before-it-closes-every-engine-test`);
- HEAD with no injected delay: 20 of 20 alone, and 20 of 20 after each of the two predecessors the CI logs name.

## The item's question, and the fix

The question was whether the status should report a replaced engine's ended thread. No. The new walk invariant 9 (a thread that reads `status` every 1 ms) went red on 9 of 10 default seeds at `b151dc39`. On every Stop or restart, the stopping projector read "The streaming thread ended" between `stop-all!`'s join and `close!` (`close!` clears `:thread`), for up to CLOSE_MS or longer. In the app that is an error flashing on every Stop.

Now `projector-status` says "ended" only for a running engine (`:running?` in the observation). `observe` reads the thread before `running?`, so an ended thread is always seen with the `running?` value that ended it.

## Tests

- `output-runtime-test`: a new `testing` block in `projector-status-picks-the-first-that-holds-test`. Red (2 failures) before the fix, then green.
- `output-runtime-walk-test`, default 10 seeds: red on 9 of 10 before, green after. `OUTPUT_WALK_SEEDS=30`: 30 of 30 green. I didn't run the 200-seed sweep: it is the integrator's.
- `output-lifecycle-test`, the whole namespace, with the tag off: 42 tests, 0 failures.
- `comments-test` and `docs-test`: green. kondo on `src test scripts`: 0 warnings. Reflection check: passed.

## Deviations

- Item 8 named `claim-run!`'s `forget!` and `output-errors/clear!` as the suspects. The log rules both out, so neither changed.
- The brief asked for a walk "step or fault". The walk already has `:fail-open` and `:block-close`. What it lacked was a check between settles, so this lane adds an invariant (the sampler), not a step.
- `thread-state-reads-the-thread-once-test` already pins the single read, so I added no new pin for it.

## Left

- The integrator runs `OUTPUT_WALK_SEEDS=200 clj -M:mac-arm:test -n laser-show.backend.output-runtime-walk-test`.
- `05-test-debt.md` #6 still lists `output_lifecycle_test.clj:817` among the `^:timing` tests. That file is the plan's, not this lane's.
- A stopping engine now shows its last status (`:streaming` or `:starting`) until the registry drops it. There is no `:stopping` state. Adding one is an owner decision for the UI.
