# Review: the engine and devices lanes

**Read at** `81659eae` against `origin/master` (`dc7a1a80`). All of it is *Read*: other JVMs were busy, so I ran no test and no mutation.

**Verdict: LAND AFTER FIXES.** No blocker. Two should-fix, both a few lines. The integrator's gate items in § 4 still stand.

## 1. Should-fix

### S1. An interrupted `(stop!)` now skips every step after `events/flush!`, not one release
`src/laser_show/app.clj:344` (`stop!`), with `src/laser_show/events/core.clj:913` (`flush!`).

- **What changed.** `events/flush!` lost its catch, and `stop!` calls it bare. `stop-streaming!`, `release-devices!` and `stop-rig-file!` each wrap theirs.
- **How it is reached.** `drain!`, `show-clock/stop!` and `gamepad/stop!` finish their work and set the interrupt flag again. So an interrupt during any of those waits makes `flush!`'s `deref` throw at once.
- **What is skipped:** `release-devices!`, `events/retire!`, `learn/retire!`, `stop-rig-file!` (the rig's last write and its lock), the gesture alarm, live edits, and clearing the exit fn, dispatch fn and write guard.
- **A second `(stop!)` doesn't mend it all.** `*app` is already nil, so `(when app …)` skips `release-devices!`: MIDI, OSC, Link and the CDJ session stay open until another app has been started and stopped.
- **Against the decision.** D2 told the owner "that one release is left undone until the JVM ends". This is more than that. It still needs an nREPL interrupt, so the shipped app isn't affected.
- **Fix.** Wrap the call in `stop!` as its siblings are, and leave `flush!` as it is:
  `(try (events/flush! 1000) (catch Exception e (log/warn e "Error waiting for the queued events")))`.
  The throw clears the flag, so the releases after it run normally. No test needed (D2). The alternative is to tell the owner the real scope.

### S2. Nothing checks that "in use" ends when a different error follows, and the reason given for dropping that check is wrong
`test/laser_show/backend/output_lifecycle_test.clj:910` (`busy-open-says-in-use-test`); guard at `src/laser_show/backend/streaming_engine.clj:250`.

- verify-2 § 2.11 accepted the drop because "no view, sub or handler reads the status's `:busy?`". Two do, and did at `5ee1aba6`:
  - `views/components/rig_strip.clj:65`: the card is `:attention` when busy, else `:fault`.
  - `status/words.clj:72`: busy comes before the network errors, so the card shows the raw error with `:fix nil`.
- **What can break unseen:** if `report-error!` only ever set `:busy?`, a laser that was in use and then lost its network would show an amber card with raw exception text and no advice. The test that stays only covers busy then streaming, which `report-ok!` clears. `output-runtime-test` has the rule given `:busy?`, not the clearing. The walk makes `:busy` faults but never reads `:busy?`.
- **Fix.** Add the step to the test that stays, about 3 lines. Hold the fault in an atom: busy with a holder, then `{}`, then nil. In between, wait for `:state :error` with no `:busy?` in the status.

## 2. Nits

- **N1. `link/release!` promises more than it does now.** `src/laser_show/input/link.clj:351`: "disconnect, once". A connect that finishes during the release is no longer disconnected (`:311`), so the socket, and a Carabiner process beat-carabiner started, can outlive Quit. verify-1 knew and the cut was approved, but neither the docstring nor `00-overview.md` § 3 says so. Fix: "a connect still running may stay connected", and a line in § 3.
- **N2. The house rule and its example disagree.** `.agents/skills/clojure-practice/SKILL.md` § 5 says to finish the release and restore the flag on `InterruptedException`, and names `worker/stop!` as the shared mechanism two lines above. `worker/stop!` now throws before `shutdownNow`. A later style review would put the catch back. Fix: one sentence there, that the app's stop path (`worker/stop!`, `events/flush!`, the two stores) isn't guarded against an interrupt, on purpose.
- **N3. A dead clause in the contract checker.** `test/laser_show/output/recording_driver.clj:84`, `(empty? in)` in `no-dark-tail?`. verify-6 ran it: nothing goes red without it, as `sender-alive?` already excuses a send in flight. Fix: delete the line. It makes the C-13 check no looser.
- **N4. The list of guards with no test is short.** `as-built-engine.md` and `00-overview.md` § 3 leave out `record-outcome!`'s run and session tokens (verify-2: only the cut test went red) and `report-ok!`'s `owns?` (green at the walk's default seeds). Harm is minor for both. Fix: add them, so whoever plans § 2.12 knows.
- **N5. `rare-failure-audit/SKILL.md:75` onward** uses cut tests as worked examples. They are dated "at `5ee1aba6`", so this is fine to leave.

## 3. What I checked and found sound

**Cover that cuts lean on.** Every test the 01, 02 and 08 reports name as cover, as corrected by verify-1, 2 and 6, is at HEAD. The pairs that cross lanes:

| Cut | Leans on | At HEAD |
|---|---|---|
| 02 F3, 07 F2 | three retired-instance tests in `core-test` | `core_test.clj:367`, `:392`, `:410` |
| 02 F5 | the UI test that stops twice, then asks devices and Link | `app_lifecycle_test.clj:96`, both `false?` checks in it |
| 02 F9 | a release nobody pressed ends nothing | `triggers_test.clj:125` (keyboard) and `:539` (a late note-off, for a cue and for HIT). The domain lane's cuts left both |
| 01 § 2.4, § 2.5 | the walk's `:drain` and `:interrupt` steps | the walk file isn't in the diff |
| 01 § 2.7 | "a throw" row, and the send that throws an Error | `not_a_frame_dark_test.clj:105`, `engine_wire_test.clj:181` |
| 08 # 1 | `join-fully`, `join-until`, `stop-all-interrupted-…` | all kept |

**Source, line by line.**
- `se/start!`: the order of `claim-run!`, `:running?`, `:thread` and `.start` is as before. The thread object is only made earlier.
- `register-and-start!` still registers and starts under the one lock.
- `can-drive?`: both writers of `:show-id` give nil without a track, and a track needs `:metadata?`. Simulated decks take the same path.
- `samples-since`: stopping at the first old sample is right for a ring with one writer.
- `networks/interfaces`: called once per scan and once per laser's address check, so an unreadable list logs that often. No timer calls it.
- `tlc.clj`: a cut or misread trace gets another step count or trace id, so it reads CHANGED (exit 3). An interrupt still exits 2.
- `get-renderer-middleware`: the branch that went can't be reached, as `dev_renderer.clj` defines the var.

**Folds.** All six rows of `a-driver-call-under-way-across-stop-test` can fail, and each now also checks one close per session. The C-3 row waits for the `:close`, then answers "empty", which is what makes the loop want to send. `stuck-send-…` kept the deadline, the warning and the call order. The whitespace host, the skipped tick's provider check and the raced start are each still asserted.

**Safety.** No safety-stage function or test in my part changed, `streaming_engine.clj`'s sanitize call included. I found no new path for light.

**Leftovers.** The names of the 161 removed tests appear in no source, test or doc outside `plans/`, but for N5. `devices-kit/on-interrupted-thread` still has a user, the walk.

## 4. For the integrator, not findings

- TLC and `OUTPUT_WALK_SEEDS=200` for 01 § 2.9, then the `Sync:` lines: both verify skills cover files that changed.
- `app-lifecycle-test/a-midi-system-that-hangs-or-throws-…` was red on loaded machines in two lanes, and at the base too. It needs one green run on a quiet machine before the land.
