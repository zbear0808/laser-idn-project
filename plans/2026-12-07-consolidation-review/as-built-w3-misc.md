# As built: consolidation wave 3, lane `misc`

**Branch:** `consolidation2/misc`, base `086de549`. Brief: `brief-wave3.md` (row `misc`).

## Commits

| Commit | What |
|---|---|
| `725ab8e8` | D2 / tech-debt/05 P3: delete `animation/modulation_diagnostics.clj` and `modulation/any-param-requires-per-point?` (its only src caller was the diagnostics file), with their two tests |
| `b6ebfc32` | D3: `colors/normalized->hsv`, `rgb->oklab`, `oklab->oklch` leave src; `colors_test` and `effects_pin_test` each build them as private helpers on `hsv-hue`/`-saturation`/`-value` and `let-oklab`/`let-oklch`, so the pin still checks those against its as-before copies, bit for bit |
| `e6253a09` | Leftover: delete `[:triggers :definitions]`'s reader `bindings/definition-action`, `triggers/matcher.clj` (its only user), `subs/trigger-definitions` and the keyboard card's read of it. `bindings/configured-action` is the trigger-map lookup. Four tests moved to the trigger map |
| `467f7c44` | F-6 ★: `jfr_profiler.clj` keeps `emit-frame-event!`, `start-recording!`, `dump-recording!`, `start-`/`stop-spike-detection!` and `spike-auto-dump!`; the rest of the REPL layer and `dev/user.clj`'s eight `jfr-*` wrappers go; `docs/PROFILING.md` and `user`'s docstring updated; the reflection baseline's `jfr_profiler.clj 13` entry deleted (the file has none) |
| `236960e7` | tech-debt/05's plan says the diagnostics file is deleted |
| `6ff2daa0` | deslop: `stop-spike-detection!` before its callers, no `declare` |

Before each deletion, `clj -M:callgraph callers` at HEAD: `any-param-requires-per-point?` had only the diagnostics file and two tests; the three colour wrappers only tests.

## Tests run

- `laser-show.animation.modulation-test`, `effects-test`: 99 tests, 0 failures.
- `laser-show.animation.colors-test`, `effects-pin-test`: 12 tests, 419 assertions, 0 failures.
- `laser-show.events.handlers.triggers-test`, `trigger-walk-test`: 38 tests, 288 assertions, 0 failures.
- Headless UI `laser-show.ui-test.settings-test`, `keyboard-trigger-test`: 33 tests, 157 assertions, 0 failures.
- `laser-show.services.show-clock-test` (calls `emit-frame-event!`): 56 tests, 0 failures.
- Dev-mode `laser-show.docs-test`, `comments-test`: 14 tests, 0 failures.
- kondo as CI runs it: 0 errors, 0 warnings. Reflection check: passed (29 outside the output path).
- JFR by hand on a JVM (event class compiled with `clj -T:build compile-java`, removed after): spike detection saw 50 of 50 slow frames, `spike-auto-dump!` saved `spike-5000us-….jfr`, `dump-recording!` saved the named file.
- No contact sheet: no frame code changed. The animation commits delete fns with no src caller and move three test-only wrappers into the tests.
- No red-first runs: no behaviour of the app changes. The JFR REPL API does change: see Deviations.

## What the moved tests keep pinning

- `keyboard_trigger_test` `bound-key-works-in-the-timeline-window-test`: a momentary key held across the timeline window, now bound with `bind!`.
- `settings_test` `keyboard-card-lists-overridden-shortcuts-test`: the same override text (`R (Retrigger), Space (Play/Stop)`), R bound in the trigger map. The disabled F11 definition had no trigger-map equivalent and goes.
- `triggers_test` `bound-agrees-with-handle-input-test`: the same table of keys and events, bound in the trigger map. Its definition-over-map precedence and disabled-definition cases are gone with definitions.
- `triggers_test` `keyboard-release-balances-a-momentary-cue-press-test` (was `…-press-only-definition-test`): the press plays the cue, the release releases it with the press's action as `:source-trigger`, and no hold stays.

## Deviations

- **`triggers/matcher.clj` deleted too:** `definition-action` was its only user (review 04 line 240 names them together). AGENTS.md's `triggers/` row says "bindings" for "matching".
- **JFR API:** `start-recording!` takes no options now (profile settings, the last 5 minutes, at most 100 MB: the `:jfr` alias's), so `parse-size`/`parse-duration` and the `:or` go. `dump-recording!` takes its file name (QUICKSTART.md's example already passes one). `stop-recording!` is deleted as part of "the rest"; `start-recording!` closes the recording before it. `start-spike-detection!`'s `(or callback …)` is an arity with a named `print-spike`. The unread `!spike-callback` atom goes.
- The three colour helpers are copied in two test namespaces, as the brief says (a private helper can't be shared).

## Requests for other lanes

- **`input-state` (`state/domains.clj`):** nothing reads `[:triggers :definitions]` now. Delete the `triggers` defstate, `domains.clj:78-81`:
  ```clojure
  (defstate triggers
    "Trigger definitions, matched by input (laser-show.triggers.bindings)."
    {:definitions {:default {}
                   :doc "Map of trigger ID to trigger definition"}})
  ```
- **`learn-controls` (`events/handlers/triggers.clj`):** no action carries `:trigger-id` now, so `update-runtime`'s `trigger-id (or (:trigger-id action) key)` (`:128`) is `key`.
- **`idn` (`scripts/callgraph.edn`):** `clj -M:callgraph dead` lists the kept JFR REPL fns as roots-unreached. Add `:keep` entries: `laser-show.profiling.jfr-profiler/start-recording!`, `dump-recording!`, `start-spike-detection!`, `stop-spike-detection!`, `spike-auto-dump!`, each `"docs/PROFILING.md: F-6 ★, a REPL tool"`.

## Left

- The three requests above.
