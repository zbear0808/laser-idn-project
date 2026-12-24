# 08: test support, tooling and small pure areas

Read at `e9f21f6e` (code of `5ee1aba6`). Everything here is *Read*: grep, `git log` and one `callgraph callers` run. No test was run. Seconds are the slowest OS in CI's `test-times-*`; the `scripts/` tests aren't in those files, so theirs are unknown.

## 1. Summary

The area holds 317 deftests and 4 shell tests. I listed every name and read the bodies of about 300, plus the 4 shell tests (not the scorecard's and stress tests' set-up). **It is mostly not bloated:** few tests here need two faults at once, and those that do are short.

| Verdict | Tests | Test lines | CI s | Lines removed from `src/` | from tooling |
|---|---|---|---|---|---|
| cut both | 4 | 82 | 0.005 | 6 | ~16 |
| cut test | 0 | | | | |
| shrink | 5 | 32 | ~0 | 5 | 4 |
| fold | 1 | ~22 | 0.35 | 0 | 0 |
| **total** | **10** | **~136** | **~0.35** | **11** | **~20** |

The gain is lines to read, not time. Finding 1 matters most because its mechanism repeats in four other areas.

## 2. Findings

### 1. A caller of `worker/stop!` that is interrupted: **cut both** (one decision with its siblings elsewhere)
- **Test:** `common.worker-test/stop-on-an-interrupted-thread-stops-and-keeps-the-interrupt-test`, `test/laser_show/common/worker_test.clj:151`, 24 lines, 0.003 s. Lines 118-149 (three helpers) and the `Thread$State` import serve only it: 58 lines in all.
- **Conditions:** a release is running (ordinary) + something interrupts the releasing thread (**unreachable**).
- **Proof:** `stop!`'s only src callers are `devices/release!`, `link/release!` and `djlink/release!`, and theirs is `app/release-devices!`, so `app/stop!`. That runs from `exit!`, `start!`/`start-test!`, a failed `-main` start, tests and the REPL. I grepped `\.interrupt`, `shutdownNow`, `future-cancel` in `src/`, `dev/`. Every `.interrupt (Thread/currentThread)` restores a flag that was already set. The real interrupts go to the gamepad thread, a discovery job, output-runtime's own executors and the workers themselves. None targets a thread that calls `app/stop!`. The one way in is a person using nREPL's interrupt during `(stop)`.
- **Harm: minor.** Without the catch `stop!` throws, `release-devices!` catches and logs it, and the next release runs. What stays open is that one release's ports, at Quit or in a dev REPL.
- **Origin:** `fbd09a0e`, by reading; "red before the fix" is the new test itself. No sighting.
- **Src:** `src/laser_show/common/worker.clj:85-90` becomes `(when-not (.awaitTermination …)`: 5 lines, and the docstring's sentence about it.
- **Goes with it:** `devices_test.clj:456`, `link_test.clj:495` and `djlink_test.clj:126` test this catch and fail without it (`input/` reviewer). Same premise, other guards: `gamepad_test.clj:207`, `output_lifecycle_test.clj:659` and `:672`, `streaming_engine_test.clj:886`, `app_lifecycle_test.clj:603`. Put them to the owner as one question: *does anything ever interrupt the thread that stops the app?*
- **Confidence:** high on the proof, medium on the cut, as it is only worth making with the siblings. **Refuted by** a caller of `app/stop!` on a pool or future that gets cancelled.

### 2. A failed mount and then a later fixture that throws too: **fold**
- **Test:** `ui-test.fixtures-test/a-later-fixture-that-throws-after-a-failed-mount-is-reported-too-test`, `test/laser_show/ui_test/fixtures_test.clj:114`, 28 lines, 0.35 s. `07-ui.md` judges it too, with the same verdict: count it once.
- **Conditions:** `start-test!` throws (uncommon) + a fixture listed after `with-app` throws. Ten namespaces have such a fixture. In nine of them that is a second, unrelated fault. `rig_card_test.clj:28` waits for the app's state, so there it may follow from the failed mount, and then it's one condition. That is why this isn't a cut.
- **Harm: minor.** The run is red either way from the mount's own error; only the second message would be lost. It can't turn red into green.
- **Origin:** `abe90726`, whose message names no sighting.
- **Fold into** `a-mount-that-throws-is-an-error-of-its-test-test` (line 89), with a throwing later fixture as a second case: about 22 lines saved.
- **Keep the guard** (`fixtures.clj:175-182`): its catch also stops such a throw from ending the whole run.
- **Confidence:** medium. A cut instead needs proof that `rig_card_test`'s fixture passes with no app.

### 3. TLC's output cut short or malformed while it exits 12: **cut both**
- **Tests:** `tlc-test/a-truncated-trace-is-an-error` (`scripts/tlc_test.clj:95`, 8 lines) and `a-malformed-state-header-is-an-error` (`:104`, 4 lines).
- **Conditions:** TLC finds a violation (ordinary) + exits 12, its normal end + its text is nonetheless incomplete or in another format (**unreachable**, as far as I can see). `sh/sh` reads the whole pipe, a killed TLC doesn't exit 12, and the jar is pinned by sha256, so its format can't drift.
- **Harm: minor and loud.** A shorter or misread trace has another trace id, so the row reads CHANGED and the exit is 3.
- **Origin:** `6c7ce7cd`, by reading. **Covered by** `a-violation-needs-tlc-s-violation-exit` (`:90`, exit 137), the way a cut trace really arrives. It stays.
- **Tooling lines:** the `problem` half of `trace-steps` (`scripts/tlc.clj:179-191`) and its uses in `read-violation` (`:216-218`, `:221-224`), about 16. `ends?` stays, since it finds where the trace stops.
- **Confidence:** medium. **Refuted by** a plan to move to a newer TLC soon: a version that prints an action's arguments in the header would meet this guard first.

### 4. A profiler slot counted but not yet written, on a wrapped ring: **cut both**
- **Test:** `profiling.frame-profiler-test/recent-stats-reads-past-a-stale-head-test`, `test/laser_show/profiling/frame_profiler_test.clj:66`, 9 lines, 0.002 s.
- **Conditions:** a laser has sent over 1,000 frames (ordinary) + the stats read lands between `getAndIncrement` and the `.set` on the next line of `put!` (rare: the gap is two instructions, and the reader runs at most every 250 ms).
- **Harm: minor.** One driver's latency row is short or missing for one refresh.
- **Origin:** `4b793139`, "review fixes", by reading.
- **Src:** one line, `src/laser_show/profiling/frame_profiler.clj:53`. Removing it also lets the read of an idle laser's ring stop at its first old sample; today it walks all 1,000 each time.
- **Confidence:** high. **Refuted by** a second writer that puts older samples at the head of a ring.

### 5. A dev middleware namespace that loads without its `middleware` var: **shrink**
- **Test:** `renderer-wiring-test/optional-tools-load-only-in-dev-test`: drop `test/laser_show/renderer_wiring_test.clj:204-213`, 10 lines.
- **Conditions:** render validation on (ordinary in dev) + `dev_renderer.clj` present but without the var (**unreachable**: the file is in this repo and defines it at line 17; the test's `:dev-validate` branch asserts it).
- **Harm: minor**, dev only. **Origin:** `db90de81`.
- **Src:** the `(nil? middleware)` branch, `src/laser_show/app.clj:76-79`, 4 lines.
- **Keep** lines 191-203: `dev/` missing from the classpath is one likely mistake.
- **Confidence:** high.

### 6. A CDJ deck with a show but no metadata: **shrink**
- **Test:** `djlink.decks-test/no-metadata-never-drives-test`: drop its first `testing`, `test/laser_show/djlink/decks_test.clj:60-64`, 5 lines.
- **Conditions:** a deck with `:show-id` set and `:metadata?` false (**unreachable**). `deck-from-status` gives a `:track` only with metadata. The two writers of `:show-id`, `with-shows` and `rematch-decks` (`events/handlers/djlink.clj:32`, `:56`), give nil without a track. Simulated decks come through the same event.
- **Harm** if it could happen: the wrong show plays, which is why the proof matters. **Origin:** `2cb19824`, the first deck model.
- **Src:** the `(:metadata? caps)` clause in `can-drive?` (`src/laser_show/djlink/decks.clj:140`), 1 line. If in doubt keep the clause and drop only the case.
- **Confidence:** medium.

### 7. Three branches in the TLC runner's tests: **shrink**
| Test in `scripts/tlc_test.clj` | Drop | Why |
|---|---|---|
| `an-operational-failure-is-a-tool-error` | `:371-376`, 6 lines; `scripts/tlc.clj:609-612`, 4 lines | Nothing interrupts a CLI's main thread; Ctrl-C ends the JVM. The `Exception` catch below still gives exit 2. From `387c961b`, by reading |
| `a-break-of-no-unchecked-invariant-stops-with-tlc-s-words` | `:166-171`, 6 lines | TLC reporting an invariant already cut from its config. The two PROPERTY cases cover the same check, so the code stays |
| `a-download-is-verified-before-it-is-published` | the `stale-part` file (`:402`, `:408-409`, `:428` and its mentions), about 5 lines | Only the code before `eb7b4c96` wrote that fixed `.part` name. The cut-short, wrong-sha and retry cases stay |

Confidence: high for the first two, medium for the third.

## 3. Keeps

**Score 5 or more**
- `worker-test/close-makes-an-older-request-stale-test` (5.0): Quit or a switch turned off while a connect runs is ordinary; `current?` is what three device owners rely on.
- `worker-test/stop-past-the-timeout-warns-and-interrupts-test` (5.0): one hung device or network call, and Quit must still end.

**Close calls**
- `app-logs-test/a-failed-stop-logs-what-it-caught-test`: one fault a case and a minor harm. Its five cases could be one table, but the saving is about 10 lines and the reason isn't rarity.
- `tlc-test/a-pass-needs-a-clean-exit`, `a-pass-needs-the-completion-banner`: rare, but without them a failed run could read as a pass.
- `tlc-test/stale-says-when-git-fails`: a git failure after `rev-parse` worked is rare, but would read as "nothing changed". 5 lines.
- `tlc-test/a-cfg-string-is-not-a-comment`: no `.cfg` here has a string today, but one is an ordinary thing to write, and the old reader checked a changed model.
- `callgraph-test/a-root-macro-roots-its-defs-before-and-after-the-hook-names-it`: our one hook names its macro since `7a27d530`, but forgetting to in the next hook is one likely mistake.
- `lanes_test.sh`, the changes made between listing and delete, the hidden untracked files and the moved detached worktree: the harm is lost work, and other agents committing meanwhile is normal here.
- `check_trailers_test.sh`, the hung `clojure`: one fault, and it would block the gate.
- `test-runner-test/an-error-outside-a-test-prints-its-warnings-test`: one fault (a failed mount), and it is how a red CI run gets read.
- `decks-test/metadata-before-its-status-test`: beat-link promises no order, so an instant double can do it.
- `rasterizer-test/non-finite-points-are-skipped-test`: one bad value, 7 lines.
- `isolation-test/isolated-sets-temp-folders-then-clears-them-test`: a throwing test is ordinary, and a leak would point at the user's rig.

## 4. Where the script misled

- **High but kept:** the two 5.0s above. A gate that stages one ordinary overlap scores like one that stages three faults.
- **Scored for one plain throw:** `wait-test`, `log-file-test/uncaught-exceptions-are-logged-test`, `jar-smoke-test`, `probe-test`.
- **Scored for words alone:** `subs-test/output-held-sub-test` ("after", "until", "while") is plain playback behaviour.
- **Under 5 or unlisted:** finding 2 scored 4.0 (in `07-ui.txt`), 4 scored 3.0, 5 and 6 weren't in my rows. Findings 3 and 7 are in `scripts/`, which it doesn't scan.
- **Signals that would help:** scan `scripts/*_test.clj`; score names with "too", "as well" or "even with", which is how a second fault was worded in findings 2 and 6; score a test that interrupts a thread higher when no src file interrupts anything but its own thread.
