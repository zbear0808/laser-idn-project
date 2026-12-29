---
name: clojure-practice
description: Clojure-on-the-JVM habits for this app. Load it when diagnosing a bug (broken, throwing, flaky or slow, and one read of the code doesn't show why), reloading changed code into a running REPL or app, writing or reviewing code on the per-frame path (effects, generators, routing, the engines, the encoder), running a style-drift review of a diff or the tree, or writing code that stops threads or executors.
---

# Clojure practice in this app

Adapted for the JVM and this repo from jlt-commons/jolt-skills (jolt-debug, jolt-watch, jolt-games' perf notes, jolt-style, jolt-concurrency). REPL mechanics are in [app-repl](../app-repl/SKILL.md), UI tests and contact sheets in [targeted-ui-testing](../targeted-ui-testing/SKILL.md), profilers in `docs/PROFILING.md`.

## 1. Diagnose a bug

1. **A loop before a theory.** Before reading code for a cause, get one command that goes red on this exact symptom in seconds, unattended: a focused test var (`clj -M:<platform>:test <name>`), a REPL call with the real inputs, `laser-show.output-watch/watch!` for what reaches the wire, or app-repl's one-shot probe. Assert the symptom, not "didn't throw".
2. **Make it deterministic.** Pin the clock (`show-clock/tick!` takes its time as an argument, and tests call it by hand), the seed (`<AREA>_SEED=<n>`, read by `laser-show.test-support.walk/seeds`) and ids (`laser-show.test-support.walk/counting-uuids`). For a flaky one, loop the trigger until it fails at a known rate. If you can't build a loop, say so and list what you tried; a hardware-only check goes in `plans/2026-11-25-manual-checks.md`.
3. **Minimise.** Cut inputs, steps and config one at a time, re-running after each, until every part is load-bearing. A seeded walk shrinks with `laser-show.test-support.walk/shrink`.
4. **Hypothesise.** Write 3–5 ranked hypotheses before testing any, each with its prediction: "if X is the cause, changing Y removes it". One with no prediction is a guess: sharpen it or drop it.
5. **Probe one variable at a time.** Inspect in the REPL first (app-repl's inline def). Log only where the REPL can't reach, at the boundaries that separate hypotheses, each line tagged `[DEBUG-<4 hex>]`; `grep -rn "DEBUG-" src test dev` finds nothing before you commit. For a slowdown, measure (section 3), don't log.
6. **Fix.** The minimal repro becomes a failing test first: watch it fail, fix, watch it pass, then re-run the original loop. A seam too shallow to replay the real chain is a finding: report it. The commit message names the hypothesis that held.

## 2. Reload into a running app

- `(require 'the.ns :reload)` re-runs each `def` and keeps each `defonce`. Atoms, executors and installed hooks live in `defonce`s (the event executor and instance atoms in `events/core.clj`, each `!shutdown-hook`); a new one goes in a `defonce` too.
- A thread keeps the fn *value* it was given; a call through a var inside a fn body resolves the var each time. The show clock's loop calls `tick!` through its var (`run-clock` in `services/show_clock.clj`), so a reload reaches the next tick. Write long-running loops the same way.
- A `def` built from fn values captures them. `laser-show.events.core/handle-event-pipeline` is `(-> handlers/handle-event wrap-…)`, so reloading `laser-show.events.handlers` (the router) or a `wrap-…` middleware changes nothing until `laser-show.events.core` is reloaded after it. The router calls each domain handler (`grid/handle` …) through its var, so reloading a domain handler namespace alone is enough.
- The app's `laser-show.events.core/instance-handler` calls `ordered-pipeline` through its var on every event, so a reload of events.core reaches it. `fx/create-app` got the `effects` and `co-effects` maps by value (`app/create-app` in `app.clj`): an edited effect fn reaches the app only after a remount (`start-test!`). `laser-show.dev.reload/reload-app-code!` reloads each namespace whose file changed since it was loaded, and all that depend on it, in dependency order, which covers everything above but that. It reloads nothing and asks for a restart when a state namespace changed, or one whose reload would redefine `Frame` or `Encoder` (`live-type-namespaces` in `dev/reload.clj`).
- Macros, `:inline` fns (`laser-show.animation.types/clamp-unit`) and `^:const` defs are expanded into their callers when those compile: reload the callers too.
- A reloaded `deftype` or `defrecord` is a new class, and old instances fail `instance?` against it. The `at` macro in `animation/effects.clj` checks `(instance? ConstantNumber r)`: a resolver made before that file was reloaded skips the branch and takes the slower `IFn$DDLD` one. Rebuild whatever holds old instances.
- A deleted or renamed def stays interned until the JVM ends, so a caller of it still passes in the REPL. Confirm a change with a focused test in a fresh `clj -M:<platform>:test`, not only in the REPL.
- The JVM runs shutdown hooks concurrently, in no set order. Don't add one that depends on another having run; the rig flush and the output drain (`install-shutdown-hook!` in `state/rig_store.clj` and `backend/output_runtime.clj`) are independent.

## 3. Code on the frame path

The per-frame path: effects and generators in `animation/`, `routing/`, `services/frame_service.clj`, `backend/` and the drivers. Most of its garbage came from boxing and seqs, not copying (`plans/2026-12-04-frame-copying/00-overview.md@ce4d3dda` §1.1 and §2, `plans/2026-12-02-encode-garbage.md@ce4d3dda`).

- Walk a frame with `reduce` and `reduced`, or an indexed `loop`, not `every?`, `doseq`, `for` or `map-indexed` per point: `every?` in `sanitize-frame` made a ChunkedSeq per point, 40 B each.
- A frame that doesn't change comes back as the same frame (a kernel run whose points keep their bits returns its input), so `identical?` checks downstream skip work.
- A Clojure fn takes primitives only with at most four arguments hinted `^double` or `^long`; with more, or an unhinted one, every call boxes. No Object helper per point (`u/clamp` takes Objects): `Math/min`, `Math/max` or `Math/clamp` on doubles. A `^double` fn that ends in `cond … :else v` boxes v, since `cond` expands to a final `(if :else v nil)`; use nested `if`s (`unit` in `animation/types.clj`).
- Hoist configs, colours, lookups and resolvers out of the loop.
- A helper that returns `[x y]` allocates a vector per call; inline its arithmetic in the hot loop and keep the helper for tests.
- A frame is a packed `Frame` (AGENTS.md "Points"): read it with `frame/x f i` … `frame/b`, build one with `frame/builder`, and change points in place only in a kernel's `double[]` (`animation/kernel.clj`). `frame/from-vectors` and `frame/->vectors` make and read `[x y r g b]` vectors for tests and the REPL, never on the per-frame path. GC flags are frame-copying phase 7's.
- Count bytes first: `clj -M:<platform>:test scorecard` (escape analysis off, so the same every run). Then time A/B/A in fresh JVMs, naming the machine and its load, and report as AGENTS.md "Speed claims" says. Profilers: `docs/PROFILING.md`.
- `(set! *unchecked-math* :warn-on-boxed)` opts a file in to boxed-math warnings, which `clj -M:<platform>:reflection` fails on, and to unchecked long arithmetic. Most of `animation/` opts in (not `safety.clj`, `test_pattern.clj` and thirteen others), as do `common/timing.clj`, `common/util.clj` and `timeline/replay.clj`; `idn/`, `backend/`, `routing/` and `services/` don't. Opting in a safety-stage file (AGENTS.md "Safety Stage") needs the owner's yes.

## 4. Style drift review

Mechanical checks only: kondo and `laser-show.comments-test` do the rest. Run it alone on a diff or the tree, or as a lens for the `review-plan` skill.

- **Alias drift:** kondo's `:consistent-alias` (`.clj-kondo/config.edn`) gives each listed namespace one alias, and fails any other. The grep finds new drift: a namespace the table doesn't list, required under two or more aliases (none when the table went in):

  ```sh
  grep -rhoE --exclude=reference_test.clj '\[[a-z][a-z0-9-]*\.[a-z0-9._-]+ :as [a-z0-9.-]+' src test dev | sort -u | awk '{print $1}' | uniq -c | awk '$1 > 1' | sort -rn
  ```

  Give it a row: the most-used alias, unless it is ambiguous or another namespace has it; then the last segment, or the last two joined (`events.handlers.X` is `X-handlers`, `views.tabs.X` is `X-tab`). No two rows share an alias. Then rename each use kondo lists. `reference_test.clj` is an outside oracle: the linter is off for it.
- **Printing:** `println` or `prn` in `src/`; the app logs through `clojure.tools.logging`. Output a REPL user asked for (a profiler report) can print on purpose: note it, don't flag it.
- A rule the codebase departs from consistently is one finding, a decision (change the code or the rule), not one per site.
- Report each as `file:line — rule — note`. Fix only when asked: the mechanical fixes in one commit, each structural one in its own.

## 5. Interrupts and shutdown

- Stop an executor with `.shutdown`, then `.awaitTermination` with a timeout, then `.shutdownNow` past it. `laser-show.common.worker/stop!` does that, and `laser-show.common.worker` (`daemon-factory`, `execute!`, `close!`, `stop!`) is the shared mechanism for a worker: use it rather than a new one.
- On `InterruptedException`, finish your own release work, then restore the flag with `(.interrupt (Thread/currentThread))`, so the caller sees it (`join-until` in `backend/streaming_engine.clj`). `worker/stop!`, `events/flush!` and `rig-store/flush!` don't: nothing in the app interrupts a thread that stops it, so they let it through and `app/stop!` logs it. Only a thread's own top-level loop may end on it without restoring it.
- Join a thread with a timeout, then check `.isAlive` and log what was left behind (`close-session!` in the same file).
