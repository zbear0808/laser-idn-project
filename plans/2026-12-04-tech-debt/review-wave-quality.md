# Review: the wave of 2026-12-12, structure, lint and docs (whole diff)

Reviewer, read-only. Diff `origin/master...e84a56bd` (base `80bead59`), worktree `tech-debt-integration`. I applied the `quality-review` skill and its don't-flag list. Check 5 (decide-and-act) and check 6 (feature logic in shared paths) found nothing: the diff moves effects and adds test helpers, and no shared path gains feature logic.

## Ran
- `clj -M:kondo --lint src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings. `clj -M:kondo --lint dev --parallel --fail-level warning`: 0/0.
- `clj -M:mac-arm:test -n laser-show.docs-test -n laser-show.comments-test`: 14 tests, 100 assertions, 0 failures.
- A boxed-math probe: `fit_guard.clj` and `effects/points.clj`, at base and at head, loaded with `*unchecked-math* :warn-on-boxed` and `*warn-on-reflection*`. Neither version gave a warning. `fit-guard/budget` is now an `IFn$OOL`, so `points.clj:43`, `:78` and `fit_guard.clj:225` get a primitive long through `invokePrim`. Taking out the `(long …)` keeps the maths unboxed. The other coercions taken out (`timeline.clj:425` `min-clip-length`, which is a double; `rig.clj:133` `known-ref?`, whose `or` always ends in a `contains?` boolean; the test files) don't change any value.
- `plans_check.clj`: plan 04's Status is flagged ✗ (finding 1).

## Should-fix

1. **Plan 04's Status and Start here** (`plans/2026-12-04-tech-debt/04-effects-namespaces.md:3`, `:11`). This is a plan-hygiene check (planning guide § Status, rule 11). The Status starts "Phases 1–2 built …", not a status word, and `plans_check` shows it as `Phases ✗`. It should start "In progress". It also says "not yet merged", which is wrong once this lands. The fourth Start here bullet is still in the future tense ("Phases 1 and 2 build together"), and there is no "Next is" line. Fix: "**Status:** In progress (2026-12-12): phases 1–2 built (`bbd0f7a1`, `508b162f`) …", plus "Next is phase 3" with what to read first. *Read*, *Ran*.
2. **The overview's rows for 04 and 09 are stale** (`00-overview.md:17`, `:22`). Rows 11 and 13 were updated; 04 and 09 were not. Row 04 still says "**open** … all six phases. **Two live bugs:** the scan catches only `Exception` …", and both bugs are fixed here. Row 09's Left still lists "P1's pipeline ns and UI helpers, P2's four small leftovers", which are built now. Each lane owned only its own plan, so the overview is the integrator's to fix. Fix: bring both rows in line with the As built sections. Next would be 04 phase 3, and 09 P3 and P5. *Read*.
3. **AGENTS.md doesn't index the new directory, and one line is wrong about `app`** (`AGENTS.md:24`, `:68`; `events/effects/async.clj:6`). This is a docs-accuracy check.
   - The `events/` row of the directory table still lists only `core.clj`, `handlers/`, `safety_guard.clj` and `show_lock.clj`. It doesn't list `effects/` (`async.clj`: off-thread work through `submit!`; `timers.clj`: `:dispatch-later` and the gesture alarm). The table is the index an agent reads first.
   - The kondo-bans line says `Platform/runLater` is allowed in "views, `events.effects.async` and `app`". `laser-show.app` neither calls it nor has a kondo exemption: only `ui-code`, `test-code` and `events.effects.async` do. The async ns docstring repeats "outside the views and app". This predates the diff, but the diff rewrote both lines.
   - Fix: add `effects/` to the row, and drop "and app" from both places. *Read*.
4. **The `:ilda/read` failure sentence is now copied, and the copies disagree** (`events/core.clj:643` against `state/ilda_files.clj:59` and `:73`). This is check 2.
   - The new `:failed` builds `(str "Couldn't read " what ": " (u/error-text %) ".")`, where `what` is the whole path or resource name.
   - The reader already builds the same sentence from the file's base name, and logs, for every `Exception`.
   - So an `Error` shows the full path, and an `Exception` shows only the file name.
   - Fix: give the sentence one home in `ilda-files` (a public `read-failure [file-name t]`, or let `read-file` and `read-resource` catch `Throwable` there), and have the effect's `:failed` call it. Severity: should-fix, but only the wording differs and only for an `Error`. *Read*.

## Nits

5. **The timers ns docstring contradicts `dispose-gesture-alarm!`** (`events/effects/timers.clj:7-9`). The docstring says "a pending one isn't cancelled when its app stops", but `app/stop!` cancels the gesture alarm. Fix: say ":dispatch-later's timers". *Read*.
6. **`run-event` overstates how closely it follows the agent** (`test/laser_show/test_support/pipeline.clj:34`). It always follows `:dispatch` before `:dispatch-n`. The agent runs the effects after `:state` and `:input/sync-learn` in the order of the handler's result map (`events/core.clj:766-773` `state-first`), so a handler that writes `:dispatch-n` before `:dispatch` runs them the other way round. No handler returning both is known to depend on that order. Fix: say so in the docstring, or follow the map's order. *Read*.
7. **A test reaches a private var** (`test/laser_show/views/chrome_reads_test.clj:54`, check 8). It mounts the private `root/tab-bar` through `@#'`. This is a stated deviation in plan 11's As built, and a rename fails loudly. Fix: make `tab-bar` public with a docstring, or leave it. *Read*.
8. **One effect log still drops the throwable** (`events/core.clj:505`). `try-open`'s log line is the only effect log left that carries only `(.getMessage t)`. Phase 2's "log lines carry the throwable" was about `submit!`'s lines, so this is still consistent with the plan. Fix: `(log/warn t "Could not open" … "with" how)`. *Read*.
9. **The skills don't name the new test helpers.**
   - `targeted-ui-testing` (`SKILL.md:54-55`) names `ui/wait-for!` but not `ui/holds-for!` (for a check that nothing happens over a window), `ui/tooltip-text` or `ui/start-test-drag!`. Plan 09 asks sibling plans to use them.
   - Nothing says how a `:flaky-mac` tag goes, which is the nightly report step.
   - Fix: add one line for each. *Read*.
10. **A stale helper name** (`prompts/refactor-clojure-file.md:63`). It still lists `u/keepv-indexed`, which this diff deletes. *Read*.

## Not flagged (don't-flag list, or sanctioned by the plan)
- `async/hand-off!` is private but redefined in `async_test` and `ui-test.testfx`, and `testfx` redefines `dd/open-dragboard!`. Both are seams the plan names, and `start-test-drag!` consolidates four existing copies of the second.
- The required `:done nil :failed nil` keys on each `submit!` call follow AGENTS.md § Defaults (lane deviation, plan 04 As built). `pipeline.clj`'s `defaults` map is given once.
- `timers/effect-dispatch-later` checks `(number? delay-ms)`. Every `:delay-ms` is a code constant or a deadline difference (`handlers/history.clj:85`, `:350`; `helpers.clj`; `projector.clj:487`), not a value from a file or device, so it isn't check 4.
- kondo's `:exclude-files "dev/cljfx/dev/help\\.clj$"` still matches on Windows: kondo unixifies the path before matching (`clj_kondo/impl/core.clj` `excluded?`, *Read* in the 2026.10.26 jar).
- **The nine linter levels** (`.clj-kondo/config.edn:19-29`): all nine are kondo info linters raised to `:warning`, and both runs are clean.
- **dev/ runs on its own.** The reason is written in the CI step, and `deps.edn`, AGENTS.md, and the integrate and deslop skills all name both runs.
- **The `event-effects` ns-group** matches `events.core` and `events.effects.*`. `events.core` lost its `Thread/sleep` and `runLater` exemptions; its only Platform call left is `isFxApplicationThread`.
- Plans 09, 11 and 13: the Status lines start with status words, and the As built sections match the code. 13 is deleted and the overview points at `5dc9e198`.

## Plan items (no fix here)
- `events/core.clj` is 1,110 lines. It was 1,143 before the diff, so the diff shrank it, and plan 04 phases 3–6 split it further.
- `events/core_test.clj` (1,068 → 1,177) gains the timers' and async effects' tests. A `test/laser_show/events/effects/timers_test.clj`, next to `async_test.clj`, would go with phase 3.
- The new shared helpers have no adopters yet: about 25 private pipeline runners, 15 undo readers, 10 tooltip readers and 4 drag starts are still copies. That is P5 by design.

## Files over 1,000 lines the diff created or grew
- src: none pushed past 1,000. `events/core.clj` was already over (1,143 → 1,110).
- test: `events/core_test.clj` 1,068 → 1,177; `ui_test/testfx.clj` 1,004 → 1,043. Both were over before.

## Copies, by what they copy
- The ILDA read-failure sentence: `events/core.clj:643`, `state/ilda_files.clj:59`, `:73`. They disagree on the subject (finding 4).
- The pipeline runner, undo readers, tooltip readers and drag starts: the shared copies are now in `test-support.pipeline` and `ui-test.testfx`, and the private ones are left for P5. They don't disagree with the shared ones in any way this diff exercises.

Verdict: land. There are no blockers. Findings 1–3 are docs and status edits for the integrator's commit, and finding 4 is a small follow-up.
