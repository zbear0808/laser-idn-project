# Test review 04: backend, devices, tooling

**Status:** Review (2026-12-26)   **Last verified against:** 1bee69153 (read at 2c53d5a26, which only adds the brief)
**Depends on:** none   **Related:** `brief-review.md`; the 2026-12-23 rare-failure review (`git show a00c551b:plans/2026-12-23-rare-failure-review/00-overview.md`); `plans/2026-12-13-tech-debt-review/05-test-debt.md`

Paths are under `test/laser_show/` unless they start with `src/` or `scripts/`. *Ran* means a src mutation in a scratch copy turned the named test red; *Read* means I compared the two by eye.

## 1. Summary

| | Lines | CI seconds (unit run) |
|---|---|---|
| Area (27,292 in `test/`, 1,416 in the tests under `scripts/`) | 28,708 | 141.5 of the unit run's 227.8 |
| Could go, net | about 1,530 (5 %) | about 8 (6 %) |
| Blocked by the don't-flag lists, for the owner (§ 2.12) | 142 more | 0.8 |

- **This area is mostly not bloat.** The big files (`streaming_engine_test`, `output_lifecycle_test`, `multi_engine_test`, `addons_test`, `lsps_test`, `sacn_test`) each hold many different rules. What can go is spread thin.
- **The largest removable group is tests of test helpers and tools**, about 600 lines (39 %).
- **One test doesn't test what its name says** and costs 3 s (§ 2.1). That matters more than any cut here.
- 39 s of the area is the output walk, 16 s the scorecard and 10 s the comment scan. None of those is a candidate.

Coverage: I read every test file in the area except the bodies of `perf/scorecard_test.clj` (metrics only listed), most of `calibration_dark_test`, `test_pattern_ceiling_test` and `not_a_frame_dark_test` (safety stage, names only), and the first 40 to 50 lines of `dmx/edges_fuzz_test` and `rekordbox/read_test`.

## 2. Findings

### 2.1 `stop-during-start-leaves-nothing-streaming-test` never stops during the start. High, *Ran*
`backend/output_lifecycle_test.clj:154-174`, 21 lines, **3.32 s**, the slowest test in the area after the walk and the scorecard.
- The start is held on `(deref go 3000 nil)`. The test then waits for the address check's result (`:165`) before it sends Stop, and that result doesn't come until the held start is let go. So the hold times out at 3,000 ms, the start finishes, and only then is Stop sent.
- Proof: timestamps in a scratch copy show 3,010 ms between "start is under way" and "the check's result is in". Changing the hold to 1,000 ms takes the test from 3.4 s to 1.4 s. It stays green in both.
- **Verdict: fix.** Stub the address check, so nothing is waited for between the hold and Stop. Saves 3 s and tests the race it names. If that isn't wanted, delete it: `output-runtime-walk-test` mixes Stream and Stop, and `drain-during-a-sync-closes-what-started-test` holds a start for real.

### 2.2 Tests of test helpers. About 393 lines, 0.5 s. Med, *Read*
| Test | Goes | Why |
|---|---|---|
| `test_support/contact_sheet_test.clj` (281) | about 190 | The sheet is a picture a person or agent looks at, so a wrong one is seen. Keep `sheet-draws-each-frame-in-its-cell-test` with its helpers, and `cue-sheet-writes-only-its-png-test` |
| `test_support/rasterizer_test.clj` (107) | all | Only `contact_sheet.clj` uses the rasterizer. The sheet test above checks colour, blanking and cell edges. `rasterizer/jpeg` (`rasterizer.clj:101-118`) has no caller but its own test, so it goes too |
| `test_support/machine_test.clj` (39) | all | It tests one printed line of information |
| `output/recording_driver_keep_test.clj` (32) | all | `:keep` only saves memory in the walk |
| `test_support/wait_test.clj` (53) | about 25 | Keep one case each for `until` timing out and `holds-for` turning false |

`output/recording_driver_test.clj`, `walk_test`, `pipeline_test`, `desc_test`, `isolation_test` and `fake_dac_test` stay: if those helpers break, other tests pass wrongly without anyone noticing.

### 2.3 `backend/idn_stream_test.clj`: byte checks that newer tests hold. 261 lines, under 0.2 s. High, *Ran*
Written 2025-12-21, before the outside decoder, the wire property and the golden existed.
- **Delete:** `channel-message-header-test` (:32), `channel-config-header-test` (:73), `service-config-tags-test` (:96), `frame-chunk-header-test` (:132), `sample-data-test` (:156), `signed-xy-wire-format-test` (:202), `timestamp-wrapping-test` (:251), the packet-size part of `utility-functions-test` (:366-382), and `get-int`.
- **Stays:** `tag-words-on-the-wire-test` (literal tag words, which nothing else has), `packet-validation-test`, `large-message-test`, the scan-duration tests and the two over-limit tests.
- **What catches it**, one mutation of `src/laser_show/idn/stream.clj` each:

| Mutation | Red |
|---|---|
| timestamp mask, duration octet | `encoder-wire-test`, `wire-property-test`, `stream-test` |
| configuration bit, routing flag | those three and `reference-test` |
| green and blue tags swapped | `wire-property-test`, `stream-test` |
| close flag | `encoder-wire-test`, `stream-test` |
| single-scan flag | `stream-test`'s golden only (only tests and the REPL pass that option) |

### 2.4 `backend/multi_engine_test.clj`: 225 lines, 0.1 s. Med
- **One rule, a test per field. 77 lines, *Ran*.** "A frame comes from its tick, not from app state": `calibration-edit-waits…` (:925), `decimate-edit-waits…` (:942), `decimate-removal-waits…` (:961), `edit-while-a-frame-is-made…` (:1022), `lasers-of-one-tick…` (:1036). `engine-reads-no-app-state-test` (:1049) makes any read of app state throw, over seven kinds of frame. Reading the calibration live turned it red along with all five. `services/show_clock_test.clj:253` `engines-read-no-app-state-test` has the same name for the rule through the clock (outside my area, not read). `same-tick-same-frame-test` stays for the provider. **`safety-edit-waits…` and `estop-and-test-pattern-wait…` stay** (safety stage). The five aren't safety tests by the repo's own check: `scripts/check-trailers:71` doesn't match them, and `check_trailers_test.sh:249` says so for the first.
- **Projector to engine config. 59 lines, *Ran*.** `create-engine-with-valid-host-test` (:51), `engine-uses-service-id…` (:104), `engine-default-channel-id…` (:118), `multiple-engines-get-unique-channel-ids-test` (:184). `output/driver_test.clj:150` `projector-config-test` has the same rows, and checks that `create-engine-for-projector` uses them. Setting `:channel-id` to 0 turned it red.
- **`engines-skip-invalid-hosts-test` (:69). 25 of 34 lines, *Read*.** Make it a table of hosts.
- **`engine-frame-equals-direct-render-test` (:326) with `direct-frame` and `tick-and-compare`. 64 lines, *Read*.** A pin from 2026-11-17, when the show clock took over rendering: it compares the clock's path with a copy of the old one. That move has landed. `sent-frames-as-recorded-test` holds what a laser is sent, and `one-laser-draws-left-and-right-halves-test` goes through the clock.

### 2.5 `input/events_test.clj`, `trigger_test.clj`, `router_test.clj`: 197 lines, under 0.1 s. Med, *Ran*
- `events_test.clj`: 128 of 144 lines. The constructor and predicate tests (:8-84) repeat map literals. The MIDI and OSC tests (:86-144) repeat `midi_test` and `osc_test`.
- `trigger_test.clj:10-57`, `midi-conversion-test` and `osc-conversion-test`: 49 lines, the same again.
- `router_test.clj:20-40`: 20 lines that read the router's own atom. Keep one test that an unregistered handler hears nothing.
- Six mutations of `src/laser_show/input/events.clj` (velocity, note-off's type, press and release swapped, control number, program number, the 127 divisor) each turned `midi-test`, `osc-test`, `mapper-test` or `learn-test` red.
- **Keep the two clamp checks** (:18-20, :31-33). Without `control-change`'s clamp, those four namespaces and `djlink-test` stayed green.

### 2.6 `backend/output_lifecycle_test.clj`: status rules through real engines. 67 lines net, 1.0 s. Med, *Ran*
- `status-shows-the-fps…` (:358, 0.31 s), `status-carries-each-lasers-load-test` (:371, 0.32 s), `status-load-counts-what-decimate-left-test` (:401, 0.33 s). `output_runtime_test.clj` tests the same pure function, `projector-status`; its rows went red when `:guard-fps` lost its rounding and when `:scan-limited?` was dropped. **Convert:** add two rows there, one with `:effect-points` and one with no record.
- `status-reports-engines-and-errors-test` and `safety-error-shows-in-status-test` stay as the wiring.
- `unknown-bit-depth-is-reported-test` (:735-741) repeats `driver_test.clj:191`. Its second half stays.
- `two-services-two-channels-test` (:128) folds into `start-streams-every-enabled-projector-test` (:112).

### 2.7 `backend/streaming_engine_test.clj`: 84 lines, 0.6 s. Med
- `target-address-resolved-once-test` (:51), 22 lines, 0.14 s, *Ran*: resolving on every send turned `idn.driver-test/a-host-is-looked-up-again-after-an-error-test` red.
- `push-driver-unchanged-by-pull-test` (:1087), 27 lines, 0.19 s, *Read*: a pin for the pull loop, which has landed. `engine-sends-once-per-tick-test` holds order and once-only. Its "asked nothing else" check can't fail, since a recording driver without `:fifo` has nothing else to ask.
- `engine-creation-test` and `engine-stats-test` (:73-87), 16 lines, *Read*: any test that starts an engine covers them.
- `driver-max-points-is-honoured-test`, second half (:1007-1017), 11 lines, about 0.25 s, *Read*: it runs six engines to read a limit that `driver_test.clj:138` has as a table.
- The stats tests define `run` and `near?` twice (:111, :142): 8 lines.

### 2.8 Two waits that are longer than they need to be. No lines, 3.1 s. Med
- `failing-open-is-reported-and-retried-test` (`output_lifecycle_test.clj:783`), 2.05 s: it waits out `REOPEN_MS` twice. Redefine it to 200, as `busy-open-says-in-use-test` does. About 1.6 s. *Read*
- `pull-driver-fills-to-lead-test` (`streaming_engine_pull_test.clj:66`), 2.15 s: it samples the queue for 2 s, and 500 ms gives about 100 samples. About 1.5 s. *Read*

### 2.9 `idn/output_config_test.clj:6-45`: 40 of 52 lines. Med, *Ran*
`wire-property-test` checks the range ends, the clamp and the scale over random points, and `encoder-wire-test` has the literals. Removing either 16-bit clamp, or changing the 8-bit rounding, turned one or both red. `nan-gives-zero-test` stays.

### 2.10 CDJ rules at two or three layers. 76 lines, under 0.1 s. Low, *Read*
- `input/djlink_adapter_test.clj:86` `packets-parse-as-the-analysis-says-test`, 40 lines: tests the packet builders. The adapter tests after it read the same fields through the adapter.
- `djlink_adapter_test.clj:211`, 14 lines: the same rule as `djlink/decks_test.clj:137`.
- The BPM rule is in `decks_test.clj:97`, `djlink_adapter_test.clj:162` and `djlink_sim_test.clj:74`. Keep the first, shrink the second by about 10 lines, drop the third (12).

### 2.11 Small ones. 189 lines. Low, *Read*
- `scripts/test_pyramid_test.clj`: about 80 of 139. A person reads that report; keep the marker, flow and ranking tests.
- `scripts/tlc_test.clj:339-342, 373-401`: 33 lines on a cut download and on Windows' `java.exe`. Keep `refuses-a-jar-with-the-wrong-sha`.
- `test_support/starter_test.clj:14, :116`: 41 lines on what the test starter show holds. The Master and morph tests there check `vibes/faders` and stay.
- `output/addons_test.clj:432-442` with its regex: 14 lines that grep the fixture add-ons' source. `:532-540`: 9 lines, a third copy of the platform rule.
- `output/api_test.clj:66`: 4 lines that names were removed.
- `output/driver_test.clj:131`: 8 lines, the same rows as `projector-config-test`.

### 2.12 For the owner: redundant, but on a don't-flag list. 142 lines, 0.8 s
Tests that decode with `idn-mock.wire` are listed as IDN oracles, so I don't propose these:
- `backend/engine_wire_test.clj`: `samples-match-quantized-input-test` (:111) and `first-message-carries-config-test` (:75) repeat `encoder-wire-test` through an engine. `duration-follows-scan-rate-test` (:267) repeats `scan-duration-examples-test` and `idn.driver-test`. 69 lines.
- `streaming_engine_test.clj:27` `close-uses-engine-sequence-test`, 25 lines: two tests in `engine_wire_test` cover it.
- `idn_stream_test.clj:310-357` `large-message-test`, 48 lines: `wire-property-test` covers it. *Ran*: a lower size limit turned that red.

Is the list meant for the decoder's own checks, or for every test that uses the decoder? If only the first, these can go too.

`idn/frame_rules_frame_test.clj:217` and `:246` (goldens of the encoder and the sample layouts, 2.1 s) are outside the safety stage's file list, but the file's docstring puts them under the owner's yes. Not counted.

### 2.13 Pyramid pass: the top rows
The top 25 rows of `tests.edn` in this area:
- **Keep, threads and timing are the point:** the five `streaming-engine-pull-test` rows (one with a shorter sample, § 2.8), `a-driver-call-under-way-across-stop-test`, the `streaming-engine-test` rows at :584, :669, :694, :812 and :942, `poll-loop-stops-and-respects-enabled-test`, the `link-test` rows, `block-send-ends-on-close-test`.
- **Keep, real files or sockets:** `damaged-property-test`, `onelibrary-test`, `scan-finds-units-over-loopback-test`, `ltc-lifecycle-walk-test`.
- **Keep, don't-flag:** the three `frame-rules-frame-test` rows.
- **Keep:** `every-namespace-comes-after-what-it-requires-test`; `coalescer-sends-only-changes-test`, which already has its pure half.

The leads named for the streaming engine (`default-duration-us`, `duration?`, `reopen?` …) are small private functions. `driver-result-defaults-test` calls their caller directly, so they need no tests of their own.

### 2.14 Rare failures added since `ecb965d73`
26 files, +535/−129. I read each new `deftest`. None needs two uncommon conditions with minor harm. The closest is `a-failing-handler-is-logged-by-name-and-not-on-every-event-test` (one uncommon condition): keep.

### 2.15 Earlier findings (`05-test-debt.md`)
- **5, the lifecycle flake under `^:timing`:** fixed, the tag is gone.
- **6, timing tests never run:** partly fixed, `nightly.yml:139` runs them.
- **8, `Thread/sleep` in tests:** open, 40 files now, 39 then.
- **9, the comment scan's 9.8 s:** open, 9.6 s now.
- The others are outside this area, or I didn't check them.

## 3. Keeps that look like bloat but aren't
- `idn/frame_rules_as_before_test.clj` (220): a copy of the old sanitizer, but it's the safety stage's.
- `backend/sent_frames_golden_test.clj` (106): the scanner-tuning plan that recorded it is still in progress (its P2 waits for the owner).
- `backend/output_runtime_walk_test.clj` (696) and `dmx/edges_fuzz_test.clj`: seeded walks.
- `dmx/sacn_test.clj` (280) and `artnet_test.clj` (153): a test per clause of an outside spec, with literals.
- `output/addons_test.clj` (675): each test is a different way for a stranger's jar to be wrong.
- `output/lsps_test.clj:310-393`: tests of the LSPS receiver, but it's the only judge of that protocol.
- `output/recording_driver_test.clj` (253): the contract checker the walk trusts.
- `streaming_engine_test.clj:603` `record-outcome-does-not-hash-the-frame-test`: a `Frame`'s hash still walks its points.
- `idn/hello_test.clj` (432): discovery with late, lost and malformed replies.
- `scripts/check_trailers_test.sh` and `lanes_test.sh`: one guards the safety gate, the other a tool that deletes work.
- `comments_test.clj:10-91`: `strip-comments` rewrites source.
- `profiling/latency_test.clj`, `input/midi_clock_test.clj`: examples and a walk that check different things.

## 4. Causes

Shares are of the 1,532 removable lines.

| Kind | Lines | Share |
|---|---|---|
| Tests of test helpers, fixtures and tools | 601 | 39 % |
| The same rule in two files or layers | 336 | 22 % |
| Examples a later property or golden covers | 301 | 20 % |
| Tests that restate the code, or read a private atom | 105 | 7 % |
| One rule, a test per field or caller | 94 | 6 % |
| Pins for a refactor that landed | 91 | 6 % |
| Tests that something is gone | 4 | under 1 % |

**Tests of helpers.**
- `efbd40b6e` (contact sheet), `9cced0ead` (`:keep`) and `948d659c9` (the `Machine:` line) each added a helper and its test together. `9cced0ead` says "Tests first … red before the change", for an option with no caller yet.
- What asked for it: `.opencode/agent/lane.md:24`, "Each behaviour change: the failing test first", which makes no exception for test code.
- `ede3489ce` made the rasterizer in `src/`. It later moved to `test_support/` with its test and the unused `jpeg`.
- **Rule:** "A test helper or a script gets a test only if breaking it could make another test or a gate pass wrongly, or delete work; one whose output a person looks at gets none."

**The same rule in two files or layers.**
- `b9c008d0a` and `9585cae53` tested one load record in the engine, the runtime and the lifecycle, and the second also in the fit guard, the view and a UI test.
- `output_runtime_test`'s pure rows hold the rule now, but the lifecycle rows stayed.
- What asked for it: planning guide rule 7 ("These become the tests") and rule 10 name the tests to add. Nothing says which layer owns a rule, or to remove the long test.
- **Rule:** "Test a rule's rows once, at the lowest pure function that computes it; each layer above gets one check that it is connected. When you add the lower test, delete the higher rows in the same commit."

**Examples a later property or golden covers.**
- `2ef31a2c3` (2025-12-21, "idn stream") wrote `idn_stream_test`. The property, the golden and the outside decoder came a year later and nobody looked back.
- **Rule:** "A commit that adds a property, a walk or a golden deletes the example tests it covers, and names in its message the mutation that proves it."

**Restating the code.** Mostly from 2025-12 and 2026-10, before today's rules. **Rule:** "Don't test a constructor, a predicate or a default by repeating its literal; name the src change that would break the app and that this test would catch." The reviewer agent already asks this of each new assertion; the lane agent isn't told.

**A test per field.** `dba29bbbb` added a "waits for the next tick" test for each input, and in the same commit the one test that covers any input. **Rule:** the "rows once" rule above covers it.

**Pins.** `ccebe4717` recorded "push unchanged" before the pull loop; `dd106de05` compared the new clock with the old render. Planning guide rule 12(b) and its tier-2 contract ask for a pin before the change, and nothing says when it ends. **Rule:** "A pin made for a refactor names what it waits for, and the commit that lands the refactor deletes it unless no other test holds the behaviour."

**Where no rule would have helped:** § 2.1. The test was green, its asserts were right, and a timeout let it through. What finds these is the slow-test list: a time close to a round timeout means the wait ran out.
