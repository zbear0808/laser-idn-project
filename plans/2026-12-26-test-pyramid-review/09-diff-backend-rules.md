# Diff review 09: backend, devices, scripts, and the rule edits

**Status:** Review (2026-12-28)   **Last verified against:** a81e778e8
**Depends on:** none   **Related:** `brief-diff-review.md`, `04-backend-devices.md`, `05-rules.md`

**Verdict: land.** No blocker, and I found no lost coverage in this area. Three small should-fixes in tests and three in rule text are worth making first. Test fixes S1 to S3 were built and run in a scratch copy, now deleted.

## 1. Findings

### S1. `drained` goes backwards when the sampler reads the clock before the state. Should-fix, *Ran*
`test/laser_show/output/recording_driver.clj:151-156`; callers `test/laser_show/backend/streaming_engine_pull_test.clj:75, 89`.
- **Cause:** the test calls `(rd/fifo-queued rec 0 (System/nanoTime))`. The clock is read first, as an argument; `@(:fifo-state rec)` is read after. If the engine thread sends in between, the entry's `:at-ns` is later than `now-ns`. The elapsed time is negative, so `drained` *adds* points: 3,000 queued at now + 20 ms reads as 3,600. Load makes the gap longer. It is the test's fault, not the app's: `:buffer-state` and `:send-frame!` both run on the engine's one thread, so their times never go back.
- **Effect:** `pull-driver-fills-to-lead-test` fails with nothing wrong in `src/`. With 15 ms between the two reads it went red twice (median 3,491 and maximum 3,619, limit 3,020). The race predates the branch; the shorter sample makes it rarer, not gone.
- **Fix:** read the state, then the clock. Drop the argument, so no caller can get the order wrong:
  ```clojure
  (defn fifo-queued
    "How many points rec's fake FIFO (:fifo) has queued for session s now, or nil
     before its first :buffer-state or send."
    [rec s]
    (when-let [q (get @(:fifo-state rec) s)]
      (drained q (get-in rec [:fifo :scan-rate]) (System/nanoTime))))
  ```
  and `(rd/fifo-queued rec 0)` at both callers. With this order the same 15 ms delay passes, and 10 plain runs passed. Don't clamp the elapsed time in `drained` instead: that would hide a real call with an old time.

### S2. `failing-open-is-reported-and-retried-test` now has 0.4 s of slack, not 2 s. Should-fix, *Ran*
`test/laser_show/backend/output_lifecycle_test.clj:714-729`.
- `(is (zero? (sends-of rec)))` at `:724` is a check in time: it holds only until the third open works. With `REOPEN_MS` at 200 that is about 400 ms after the first failure. A 500 ms stall after `:error` is seen turned it red (7 sends).
- **Fix:** check the order of the calls instead, after it streams. Replace `:724` and the `let` at `:726-727` with:
  ```clojure
  (is (= [:open :open :open] (filterv #{:open :send} (take-while #(not= :send %) (map first @(:calls rec)))))
      "tried again after each failure, and nothing is sent without a session")
  ```
  This passed with the same stall. The wait for `:error` at `:722` still needs the state seen within those 400 ms, which is a poll that starts at once.

### S3. The race test's hold can still expire without a failure. Should-fix (small), *Read*; fix *Ran*
`test/laser_show/backend/output_lifecycle_test.clj:155-158`.
- The test now does hold its race (§ 2). But the hold is still `(deref go 3000 nil)`, whose timeout is ignored. That is how the old test passed while testing nothing. The two waits before `go` may take up to 3 s each, so together they can outlast the hold and stay green.
- **Fix:** use the helper that exists, which has no timeout: `se/start! (wait/gated se/start! entered go)` (`test_support/wait.clj`), and drop the `start!` binding. `go` is delivered even when an `is` before it fails. 25 runs passed, and the broken `src/` in § 2 still turned it red 3 times of 3.

### S4. "A pin goes in the last phase" can be read as "is added in". Should-fix, *Read*
`AGENTS.md:117` ("A refactor's pin goes in the refactor's last phase") and `.agents/rules/planning-guide.md:26` ("the pin goes in the plan's last phase").
- Beside "a pin committed before the change", "goes in" reads as where to put it. That is the opposite of the rule. AGENTS.md matches the text the owner approved word for word, so this is a wording fix, not a new rule.
- The planning guide also leaves out AGENTS.md's condition, that a case only the pin catches moves first. And "It pins the behaviour it means to keep" has two different "it"s.
- **Fix, AGENTS.md:** "A refactor's pin is deleted in the refactor's last phase, after any case only it catches has moved to a lasting test, …"
- **Fix, planning guide:** "… and a pin committed before the change (a byte test, a golden recorded first, or a round trip) for the behaviour the plan means to keep. The plan names the test or walk that holds that behaviour once the change is done, and deletes the pin in its last phase, after any case only the pin catches has moved there; a safety-stage pin stays. Where the plan means to change the output, it changes the pin in the same commit."

### S5. `deslop` now forbids what AGENTS.md asks for. Should-fix, *Read*
`.agents/skills/deslop/SKILL.md:30`: "Never delete or loosen an older test". The old sentence ended in "here", which kept it to this pass. AGENTS.md:117 says "A commit that adds a walk, property or table deletes the examples it covers", and those are usually older tests. A lane that reads both has two orders.
- **Fix:** "In this pass, never delete or loosen an older test, or any test of the safety stage, an oracle, a walk or a bad value."

### S6. `desc/label-texts` has no caller. Should-fix, *Ran* (a name count over both trees)
`test/laser_show/test_support/desc.clj:129-133`. Commit 5789150fa deleted its two callers. **Fix:** delete it. It is the only helper in the whole diff left without a use.

### Nits
- **N1** `.agents/rules/planning-guide.md`, template § 8 still says "(named test vars + fixtures)". Rule 10 now wants the layer, and existing vars before **NEW** ones. Make it "(rule 10: existing vars first, then **NEW**; fixtures, layer)". *Read*
- **N2** `test-resources/test-pyramid-fixture/test-pyramid.edn` keeps `fx.core/gone`, `fx.gone` and `src/fx/gone.clj`, which only the deleted `check-names-what-the-config-has…` test read. Delete the three entries. *Read*
- **N3** `src/laser_show/idn/stream.clj:135` `packet-size-without-config` lost its last outside caller and can be `defn-`. So can `handle-update-keyframe-param` (`events/handlers/keyframe.clj:192`), `handle-set-interpolation` (`:254`) and `vibe-cell-blocked` (`subs/vibes.clj:305`), from the other lanes. *Ran* (`callgraph dead` on both trees). The diff adds no dead `src/` var.
- **N4** `plans/2026-12-09-protocols/05-phase-p5-raster-ndi-citp.md:145, 168` plans to reuse `rasterizer/jpeg`, now deleted. That phase is open and waits for the owner. Add "(deleted with its test; `git show b011aba79:test/laser_show/test_support/rasterizer.clj`)". *Read*

## 2. Does the fixed test hold its race?

Yes. *Ran*:
- **Held:** in 15 of 15 runs the start still had the lifecycle lock when Stop reached `submit!`.
- **It can fail:** with Stop made to run at once on the caller, without the lock or the lifecycle thread, it went red 6 times of 6. "Nothing streams after Stop" was red in each.
- **Flakes:** none in 20 runs as committed. Its other waits are the ones its neighbours use.
- **Why the future is needed:** `submit-stop!` takes the lock that the held start has, so Stop sent from the test's own thread waits for the hold to end. That, not only the address check, is what used up the 3 s. Without the `hello/check-unit` stub the test still passed in 0.5 s. Keep the stub: it takes the network out of the test.
- **One limit:** `stop-entered` is delivered just before `submit-stop!` takes the lock, so a badly timed stall could let the start finish first. The test would then pass without the overlap. It can't fail for that reason.

`pull-driver-fills-to-lead-test` at 500 ms still takes about 100 samples, enough for its median and maximum. Its only flake is S1.

## 3. Cuts checked

| Cut | How | Result |
|---|---|---|
| Status through real engines (04 § 2.6) | *Ran*: gave `update-stats` the target interval in place of the frame's duration | `driver-result-defaults-test` red |
| `push-driver-unchanged-by-pull-test` (§ 2.7) | *Ran*: gave the push provider a request | `engine-sends-once-per-tick-test` and others red |
| `new-project-has-no-shows-test` (§ 2.11) | *Ran*: made New keep the old show library | `new-and-open-chase-afresh-while-timecode-runs-test` and `new-and-open-wait-for-the-take-test` red |
| `engine-frame-equals-direct-render-test` (§ 2.4) | *Read* | `sent-frames-as-recorded-test` compares on every CPU, not only arm64 |
| `:effect-points` rows (§ 2.6) | *Read* | the new row in `output_runtime_test`, `recount-counts-what-is-drawn-test`, and `multi_engine_test:654-690` |
| Metadata before its status (§ 2.10) | *Read* | `decks-test/metadata-before-its-status-test`, the same sequence |
| BPM through the adapter and the simulator (§ 2.10) | *Read* | `decks-test/bpm-is-the-playing-tempo-test`; one adapter row stays |
| Windows-only add-on (§ 2.11) | *Read* | the platform table above it; the fixture is still used by `addons_settings_test` |
| `idn-bit-depth-default-test` (§ 2.11) | *Read* | its one row not held elsewhere (`{:xy-bit-depth 8}`) was added to `projector-config-test` |

- **Set conditions:** both input clamp checks stay, D5's decoder tests stay, and `safety-edit-waits…`, `estop-and-test-pattern-wait…` and `same-tick-same-frame-test` are untouched.
- **Kept back on purpose:** the download tests in `scripts/tlc_test.clj`. That is right: `refuses-a-jar-with-the-wrong-sha` doesn't cover a cut download.
- I took 04's own *Ran* cuts (§ 2.3, 2.5, 2.9) as proved.

## 4. The rule edits

- AGENTS.md has 00 § 5's three texts word for word. *Ran*
- Every row of 05 § 6.2 is in, in 05's words or close to them, and so is the report from § 7. `lane`, `reviewer`, `quality-review`, `targeted-ui-testing`, `review-plan` and `integrate` agree with AGENTS.md and with each other. The exceptions are S4, S5 and N1.
- The timeline tour paragraph removed from `targeted-ui-testing` went with its file. `LASER_SHOW_VISUAL` is still read by `compact_editors_test`, whose docstring explains it.

## 5. Structure, across the whole diff

- No `src/` behaviour changes: two docstrings, which now name the right test. So checks 1 to 8 of `quality-review` have nothing to look at, except N3.
- Unused helpers: S6 only. No resource file is left without a reader. kondo is clean on `src test scripts`.
- Stale names outside `plans/`: none in `src/`, `docs/`, `.agents/` or `test-resources/`. `scripts/check_trailers_test.sh:215` uses a deleted test's name inside its own made-up file, which is fine. Older plans name deleted tests as history; only N4 is about work still to do.
- Copies: `run-stats` and `near-fps?` replace two copies each. I compared the new `deftest`s by name only, not each one's cases; the other area reviews own those.
