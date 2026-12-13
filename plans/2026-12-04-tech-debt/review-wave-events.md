# Review: the tech-debt wave, events and effects (plan 04 P1–P2)

**Reviewer:** read-only, at `e84a56bd` on `tech-debt/integration`. **Scope:** `src/laser_show/events/**`, `src/laser_show/app.clj`, `.clj-kondo/config.edn`, and their tests (`git diff origin/master...e84a56bd`).

**Ran:** `clj -M:kondo --lint src/laser_show/events src/laser_show/app.clj test/laser_show/events test/laser_show/test_support --parallel --fail-level warning`: 0 errors, 0 warnings. `clj -M:mac-arm:test -n laser-show.events.effects.async-test -n laser-show.events.core-test`: 57 tests, 295 assertions, 0 failures. The `future` ban, checked with kondo on stdin (`--cache false`, so the worktree's cache stays as it was): `future` and `future-call` error in `events.core`, `events.effects.timers` and a made-up `events.effects.files`; in `events.handlers.*` the handler ban already errors; `events.live-edits` is outside the ban, as the plan intends.

## Verdict

No blockers and no should-fix findings. The branch keeps what each effect dispatches, and the kind of thread it does it on. The only changes are the ones the plan makes on purpose.

## What was checked

**Shutdown and restart (04.2 ★).**
- `timers/executor` and `async/pool` are `defonce` delays of daemon executors, made on first use and never shut down. So `app/stop!` and the next `start-test!` reuse them, and no `RejectedExecutionException` can come after a stop.
- A timer or pool task still pending at `stop!` calls the dispatch fn its effect was given. That fn is the old app's cljfx dispatcher, which sends to the old agent, where `instance-handler` drops the event (`dropped`, INFO) because the instance is no longer `live?`. This is decision 2 as answered.
- `stop!` still calls `timers/dispose-gesture-alarm!` after `events/retire!`, in the same order as before (`app.clj:333`).
- Idle pool threads end after 60 s. The timer thread lives as long as the JVM, as the gesture alarm's thread did.
- The clojure-practice §5 checklist (`.shutdown`, `awaitTermination`, `.shutdownNow`) has nothing to stop here, by decision. Neither executor is ever interrupted, so no `InterruptedException` path is lost.

**Effect order and thread.**
- The registry's map order and `state-first` haven't changed. Phase 6, follow-ups last, isn't built.
- All nine pool tasks were bare futures before. `:pool` passes on the caller's bindings with `bound-fn*`, as `future` did, `*agent*` included. `current-instance` reads `*agent*`, but no pool `:work` calls it.
- `:dispatch-later` now fires from `laser-show-timers` in delay order. Before, each timer had its own sleeping thread, and the order was a race.
- The gesture alarm's task now also gets the caller's bindings. That does no harm: `strict-events?` reads a system property, not a binding, and Clojure's `nested` send hold-back is a ThreadLocal that isn't passed on.
- The four FX effects still run their work and their dispatch on the FX thread, in `runLater`'s FIFO order. So a clipboard write followed by a read in one turn keeps its order.
- `:system/open-folder` now reads the folder opener on the event thread (a deviation listed in As built). Its Future is still returned.

**Failure paths.**
- **Scan:** an `Error` now ends the scan as `:projectors/scan-failed` with its `:scan-id` (`a-scan-that-throws-an-error-still-ends-test`).
- **`:rig/flush`:** `:then` is dispatched both on success and when the wait throws, and nothing is dispatched without a `:then`. Pinned by `rig-flush-dispatches-then-even-when-the-wait-fails-test`, and Exit's carried-then path is unchanged.
- **Save, open, debug-save, rekordbox, add-on install:** each failure event keeps its shape (`assoc` where it was `merge`, same result).
- **ILDA read:** it gained a `:failed`.
- **Recent read:** a failure still dispatches nothing, and an `Error` is now logged with its throwable.
- **File chooser without a toolkit:** it answers "cancelled", per decision 3.
- **Errors swallowed?** No `Throwable` is dropped without a log line:
  - `async/run-task` logs a throw in `:work` at the task's level, with the throwable.
  - A throw in `:done`, `:failed` or `dispatch` is logged at ERROR, and the pool's Future holds it.
  - `timers/schedule!` logs a task's throw at ERROR and goes on to the next timer. Before, the gesture alarm's executor dropped such a throw silently.
  - A `VirtualMachineError` gets the same treatment, logged and then not rethrown. That is no worse than the bare futures, which dropped it without a log line.

**The `future` ban's scope.** The `event-effects` ns-group (`^laser-show\.events\.(core|effects\..+)$`) merges with `laser-show.events.core`'s own `discouraged-var` offs: `src` lints clean, so `swap-state!` and the rest are still allowed there, and the ban fires (above). The `Thread/sleep` exemption for core is gone and nothing needs it. The `runLater` exemption sits on `events.effects.async` only. `grep runLater src` outside the views finds only `async.clj`, which matches its docstring and AGENTS.md:68.

## Findings

All nits; none blocks the land.

1. **nit: `events/core.clj:391`, the scan's `:failed` uses `(ex-message t)`.** An `Error` such as a JVM-thrown `StackOverflowError` has no message, so the notice says only "Could not scan the network" (`handle-projectors-scan-failed` drops a blank error). Every other pool task uses `u/error-text`, which falls back to the class name. Suggest `u/error-text` here too, and updating the test's expected `:error`.
2. **nit: `events/core.clj:642`, the ILDA `:failed` sentence uses the whole path.** It reads "Couldn't read /full/path/x.ild: …", while `ilda-files/read-file` names only the file ("Couldn't read x.ild: …"). The two failure paths say it two ways.
3. **nit: `async.clj` `send!`, a refused `:on :fx` hand-off logs a throw from a synchronous dispatch at ERROR instead of rethrowing it.**
   - This happens in tests with no toolkit and no app.
   - Before, `:clipboard/read` and `:window/set-fullscreen` dispatched from their catch, so a handler bug there reached `guard-all`, and strict events rethrew it.
   - It affects only the no-toolkit path, and the pool path was never strict. Note it if strict events are meant to see every follow-up.
4. **nit: `.clj-kondo/config.edn`, the `event-effects` pattern also matches the effects' test namespaces** (`laser-show.events.effects.async-test` matches `effects\..+`), so they can't call `future` either. That does no harm and nothing uses it today, but it isn't what the message says ("an effect's off-thread work"). `(?!.*-test$)` or `effects\.[a-z-]+(?<!-test)$` would narrow it, if wanted.
5. **nit: one timer thread runs every timer's dispatch.** In the app that dispatch is an agent `send`, which doesn't block. Without an app (unit tests), the dispatch runs the whole handler synchronously on `laser-show-timers`, so a slow late handler delays every other timer.
   - Late notice timers that fire inside a later test were already there; plan 04 § 9 leaves fake timers to plan 09.
   - This is expected and needs no change; it matters only when reading a hung run.

## Remaining risks

- The headless UI suites (clipboard, addons-settings, menu-bar fullscreen, main-window chooser, reentry's dispatch-later, app-lifecycle) weren't run here; CI is running them.
- Phases 3–6 are still to come. Phase 6 (follow-ups last) is the one that changes effect order. It needs the 200-seed trigger-walk sweep and the output-walk sweep that § 8 names.
