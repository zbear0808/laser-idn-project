# Review: the whole diff

At `81659eae`, against `origin/master` (`dc7a1a80`); the integrator's `b92eb1af`, made meanwhile, already fixes one nit I had (the log line of a dropped Open). All *Read*: other JVMs were busy, so I ran no tests and no mutations. "Nothing goes red" below comes from the verify reports' mutations plus a search for the tests at HEAD.

**No blocker. Four should-fix (three are text), and nits.** No removed test turned out to be the only cover for something likelier or worse than the overview accepts, except where finding 1 says so.

## Should-fix

### 1. An interrupted `(stop!)` skips more than "that one release" (D2)
`src/laser_show/app.clj:344`, `src/laser_show/events/core.clj:923`; `00-overview.md` D2.

- D2 told the owner that without the guards "that one release is left undone". The device releases and the rig write do sit in a `try` of their own in `app.clj`. `(events/flush! 1000)` doesn't, and since its catch went it throws `InterruptedException`.
- It doesn't need the interrupt to land there. `join-fully` (the show clock's and gamepad's stops) and `drain!` each set the flag again when they finish, so an interrupt during any of them makes the next `flush!` throw at once.
- `stop!` then ends before `release-devices!`, `events/retire!`, `learn/retire!`, `stop-rig-file!`, `set-dispatch-fn! nil` and `guard-writes! nil`. A second `(stop!)` does the rest **except the devices**: `*app` is already nil, so `when app` skips them. The MIDI inputs, OSC, Link and the CDJ session stay open.
- Only a REPL can reach this, so D2's answer may well stand. The harm it was given is understated, though, and `stop-on-an-interrupted-thread-…` (07 F9), which would have shown it, is gone.
- **Fix:** give the flush the `try`/log its neighbours have (`stop-streaming!`, `release-devices!`, `stop-rig-file!`): about 4 lines, no test. Or correct D2's text and tell the owner.

### 2. § 3's list of untested guards is incomplete
It names six. The table below adds those the as-built and verify notes report, or that I found. All are minor by the notes' own reasoning, but § 3 is what the owner accepted. **Fix:** put the table in § 3. The plan is deleted once done, so also decide whether the list should outlive it (the `rare-failure-audit` skill is one place).

### 3. Text that still describes what went
- `plans/2026-11-25-manual-checks.md:393`, under "Decided": "An Exit queued behind the unsaved-changes question … a queued Open still opens its file." The queue is gone (D3). Say that both are dropped, or delete the line.
- `.agents/skills/verify-output-lifecycle/SKILL.md:21` and `.agents/skills/verify-safety-stage/SKILL.md:23` still list "a cut-off trace" as exit 2. 08 F3 removed that check and fixed only `create-formal-verification-skill`.
- `src/laser_show/events/handlers/chain/helpers.clj:18`, `for-owner`: "Other chains are made by their first write." `:chain/set-items` no longer makes one for a cue or an effect cell.

### 4. The overview's status is out of date
`00-overview.md:8` says "Nothing has been deleted", and `:12` says the build is next. § 3 still describes the list-paste bug and the three tests as to do; all are done.

## The untested guards, for § 3

Already there: `send-provided!`'s own `@running?`, 02 F7, 02 F8, 04 F7, 04 F4 (two clauses), 01 § 2.3's close after a reopen throw.

| Guard still in src, with no test (or none on a push) | From |
|---|---|
| `recover!`'s second `@running?`; the session taken at the throw; the second `late?`; a second stop's deadline | engine as-built |
| `pull-loop`'s own `@running?`: the C-3 row goes red only with both reads gone | verify-2 § 2, engine as-built |
| `record-outcome!`'s run and session tokens; `report-ok!` ignoring a stopped run (green at the walk's default seeds) | 01 § 2.2, verify-2 § 2 |
| `:busy?` clearing on a later plain error | 01 § 2.11, verify-2 |
| `drain!`'s second wait (untested before too) | verify-1 § 3 |
| `join-fully`'s loop on an interrupt, its one real path being an LTC line's close; the stops of the show clock and the gamepad that promise it in their docstrings | 02 F1, 06 R5, verify-1 § 1 |
| the show clock's warning when its last tick outlasts the wait | 06 R5 |
| djlink's restored interrupt; djlink refusing a request after `release!` (the app-lifecycle test checks only the devices and Link) | 02 F1, F5 |
| `:rig/flush`'s `:failed`: without it, a wait that throws leaves Exit doing nothing | 03 F9 |
| a throw in a timer's dispatch being caught and logged | 03 F7 |
| a stale scan *failure*; a scan result delivered twice | 04 F9 |
| the refusal to open or refill the unsaved-changes question with a generic event | 04 F8 |
| `:show-clock/cue-ended` with no run or no position ids, and the `contains?` checks on a chase report. **On the path that can start output after Stop** | 04 F11, D7 |
| Capture's clamp at a restart. Without it a phrase lands a bar late | 05 F6, verify-5 § 3 |
| `stamp-new` keeping `:pass-floor`, and `open-pass` keeping `:nil-stamps`: only `RECORD_FUZZ` seed 34, so nightly, not on a push | verify-5 § 4 |
| the effect's id in `slider-source-id` | 07 F6 |
| `replace-learn-listener!` comparing ids (untested before too) | verify-6 § 3 |
| a stopped app's late result from MIDI, Link, a scan or a learn going to the app that asked. The three `core-test` tests hold the dropping, not the routing | 02 F3 with 07 F2, verify-1 § 4 |

## Cuts that lean on each other

I took every test name in the area, verify and as-built notes, resolved the abbreviated ones, and looked for each at HEAD: 161 names are gone, 26 are new.

- **07 F3 and 04 F1** is the one real pair, and the ui lane's fix holds: `pick-queued-…` and `modulate-queued-…` are there. The cover is also better than its note says. The ordinary handler tests for modulator fields and both colour edits name the effect by instance and give no place, so a handler that went back to `:effect-path` would fail them.
- **07 F2, 02 F3 and 03 F5:** all three `core-test` tests they need are there.
- **07 F4 cites two learn tests that 04 F3 cut or halved.** The four that verify-4 saw go red without the learn id are all there.
- **07 F2 cites `only-the-scan-in-progress-…`, which 04 F9 cut.** `scan-result-is-kept-test` holds the stale result; the stale failure is in the table.
- **06 R5, 05 F7, 07 F9 and 08 # 1** cite each other and all went. They rest on "only a REPL interrupts": see finding 1.
- **03 F2 and F9:** `try-again-writes-the-rig-and-quits-test` uses the real writer, and `exit-waits-for-a-rig-write-in-flight-test` is there.
- **06 R2:** both tables are there, with the `:allowed? false` case verify-5 asked for.
- **02 F5** needs `stop-writes-nothing-and-closes-each-device-once-test`: there.
- **04 F2** needs `refs_test`'s refusal, held-key and replaced-cell rows: there, after the lane's own rewrite.

## The src diff

- **Safety:** no file under `idn/`, nor `animation/safety.clj`, `events/safety_guard.clj` or `backend/multi_engine.clj`, changed. In `streaming_engine.clj` only `start!` changed. I found no new path for light.
- **`se/start!`** now sets `:running?` before `.start` with no catch. Only the JVM failing to make a thread could throw there. The entry would then stay in the registry as "running" and the rest of that sync would be skipped (`run-next!` logs it). D4 accepts this. The TLC run and the 200-seed walk are still owed.
- **`run-inline`:** a retired app's follow-up now runs its pure handler, and `guard-all` drops its effects. Correct.
- **The grid refusing timelines:** a save goes through the same check, so a timeline that got into the grid would block saving. By the render lane's search and verify-5's, only a project file could bring one, and that is now refused.

## Nits

- `events/handlers/chain/core.clj:37`: `cell-gone?` is a second "owner is gone" check beside `for-owner`'s `missing-owner?`. Putting it there would cover `:keyframe/*` and `:modulator/*` too. I found no late sender of those that needs it, and tests that build a chain by first write may object, so later is fine.
- Dead now that the grid holds no timelines: `[:chains :cue-chains]` in `cue-domains` (`handlers/timeline.clj:626`, noted by the render lane), its normalizing in `persistent.clj:304`, and the chase branches of `toggle-chase` for a cue key (`handlers/grid.clj:40`).
- Tests of a state the grid can't hold: `grid_trigger_test.clj:241` (a chasing timeline in a cell) and `[4 1]` in `engine_fuzz_test.clj`.

**Structure checks:** no src file passes 1,000 lines. No new `or` default, hand-made finite check or wrong dependency direction; the diff removes one `Double/isFinite`. The only second copy of a check is the first nit.

**Verdict: LAND AFTER FIXES** (1 to 4; then the gate, with TLC and the sweeps the as-built notes ask for).
