# 09 · The test suite as code

Read at `120e3daba`. Paths are under `test/laser_show/` unless they start with another top-level folder. *Ran* means a one-shot JVM on a scratch script outside the repo that called the real test helpers. No suite, sweep or timing test was run, and nothing was timed.

## 1. Summary

The suite is in good health. Its hard parts are sound: the recording driver, the LSPS receiver, the fixtures, strict events, the runner and the shrinker. Global state is reset well: of 29 unit namespaces run in one JVM, one left something behind (*Ran*, § 3). No `:flaky-*` tag is left on any test. The debt is in three places. A flake whose cause is known still turns sweeps red. One safety walk can find a failure and pass. And several small things (running an event, firing a mouse event, reporting a failed walk) are written again in each file, with copies that disagree. Nothing here loosens or deletes a safety, oracle or bad-value test.

## 2. Findings

### 1. The output walk's "0x11" failure has a known cause, and nobody joined the two notes
**Jank · High** · *Ran* (reproduced)

**Sites**
- `test_support/fake_dac.clj:20-34` (`with-checked-dac`), `backend/output_runtime_walk_test.clj:618-623` (`stream-rules`), `backend/output_lifecycle_test.clj:260`, `:468`
- `src/laser_show/idn/hello.clj:330` (`check-unit`, whose socket gets a free port on any address)
- The notes: `plans/2026-12-16-walk-races/plan.md` § 2 (seeds 86, 59 and 1, "None is reproduced") and `plans/2026-12-04-tech-debt/09-test-suite.md:15` (the cause, dated 2026-12-28)

**What's there.** On macOS the OS can give `check-unit`'s socket the port the fake DAC already holds on 127.0.0.1. The DAC answers the scan request to that port, so the answer comes back to the DAC itself. The mock records a Hello command 0x11 and `violations` reports it. I opened sockets until one got the DAC's port (12,262 sockets), then called the real `check-unit` on it. The result was the walk's failure: `command 0x11: not an IDN-RT command`, sequence 1, from the DAC's own port.

**What it costs.** Three red 200-seed sweeps, each followed by re-runs that pass. The races plan is still open and tells the next reader to reproduce seeds on an idle machine. A seed can't reproduce this, because the OS picks the port. "Always step 16" isn't a clue either: the walk takes 15 steps and reads the stream rules only after the last one (`output_runtime_walk_test.clj:665-667`).

**Fix.** In `fake_dac.clj`, add one `violations` function that leaves out a datagram only when its source port is the DAC's own and its command is a Hello reply (0x11 or 0x13). Use it at all four sites. Close § 2 of the races plan. The 0x11 rule stays as strict for every other port, and the pinned library doesn't change.

**Files:** 3 tests, 2 plans. **Size:** S. **Risk:** low. A port-and-command match can't hide an app fault, since the app never sends 0x11 or 0x13. **Held by:** `test_support/fake_dac_test.clj`, with a row that a 0x11 from another port still fails.

**Tried to refute.** The old failure logs named ports 59947 and 57510 but not the DAC's port, so I can't prove that those three were this. Command, sequence number and place all match. If 0x11 shows up again after the fix, it is something else, and the message will say so.

### 2. The test pattern's ceiling walk can find a failure and pass
**Jank · Med (a safety test; the fix only tightens it)** · *Ran*

**Site.** `backend/test_pattern_ceiling_test.clj:176-183` (`check-cases`)

**What's there.** The walk finds a failing case, shrinks it, then asserts `(is (nil? failure))`. That `failure` is the shrinker's, not the walk's. `walk/shrink` returns `:failure nil` when the steps don't fail again on replay (`test_support/walk.clj:28-31`), so a failure that happens once becomes a pass.

I called `check-cases` with a stand-in check:

| The check | Result |
|---|---|
| fails every time | 3 failures (one a seed) |
| fails once, not on replay | 1 pass, 0 failures |

**What it costs.** Nothing today, as far as I know: the check looks deterministic. But a fault that depends on state or order is the kind a walk is for, and this one would drop it without a word.

**Fix.** Assert on the case the walk found, and print the shrunk chain only as detail, as the other walks do. No expected value, tolerance or seed count changes. Finding 5 would make this mistake impossible.

**Files:** 1. **Size:** S. **Risk:** none for a green run. **Tried to refute:** I read the reports of all 27 other test files that call `walk/shrink`. Each asserts on the first failure, or fails outright.

### 3. Fourteen copies of "run an event and what it dispatches", and most drop part of it
**Parallel concept · Med** · *Read*, and *Ran* where said

The shared one is `test_support/pipeline.clj:25` (`run-event`). It follows `:dispatch`, `:dispatch-n` and an answered `:show-clock/read`, and refuses an unregistered effect. 26 files use that namespace. These follow events on their own:

| Site | `:dispatch-n` | Clock read | Returns | `:time` |
|---|---|---|---|---|
| `events/show_lock_test.clj:37` `run` | dropped | – | state | 1000 |
| `events/output_sync_test.clj:31` `run` | dropped | – | **last** turn's effects | none |
| `events/rig_autosave_test.clj:29` `run` | dropped | – | **last** turn's effects | 1000 |
| `events/rig_handlers_test.clj:346` `run-through` | dropped | – | **last** turn's effects | 1000 |
| `events/recording_handlers_test.clj:38` `rh-run` | dropped | yes, and then drops `:dispatch` | state | 100000 |
| `events/dark_contract_test.clj:70` `dark-contract-step` | followed | – | state and **every** turn's effects | given |
| `events/handlers/input_test.clj:200` `piped` | followed | – | state | 0 |
| `timeline/recording_test.clj:58` `a-run` | dropped | – | state | given |
| `timeline/recording_spans_test.clj:39` `sp-run` | dropped | – | state | given |
| `timeline/recording_walk_test.clj:110` `w-run` | dropped | yes, and then drops `:dispatch` | state and problem | given |
| `timeline/transport_walk_test.clj:77` `run` | dropped | chase only | state | given |
| `vibes/engine_fuzz_test.clj:81` `run` | dropped | chase only | state | given |
| `test_support/subs.clj:68` `handle` | dropped | – | context | 0 |
| `test_support/desc.clj:31` `run` | followed | – | state, handlers only | none |

`events/trigger_walk_test.clj:216` (`c-handle`) also runs every effect in the app's order, against a world. That is a different job.

**What it costs**
- *A false "no refresh".* `output_sync_test` asserts that an edit asks for no engine restart, and reads only the last turn. A refresh asked for on the first turn would be lost. I recorded every turn of the three files that return the last turn's effects (49 calls). Four had a second turn, and in none did the first turn hold anything but its `:dispatch`. So no test is wrong today; the helper just can't see it.
- *Dropped follow-ups.* `src/` returns `:dispatch-n` from `events/handlers/triggers.clj:194`, `:222` and `events/handlers/input.clj:135`. The walks that drop it don't send those events today. The first one that does will test a state the app never has.
- *The wall clock.* A runner that passes no `:time` lets a handler read the machine's clock.

**Root cause.** `run-event` returns only the state, so a test that needs effects can't use it.

**Fix.** In `pipeline.clj`, add `run-turns`, which returns `{:state … :turns [{:event … :effects …}]}`, and make `run-event` its `:state`. The ten handler and timeline copies become calls to one or the other, and `output_sync_test` asks "did *any* turn refresh?". Leave `desc/run` apart: it skips the pipeline on purpose, and says so. Leave `c-handle` and `w-run`'s own invariant check, but let `w-run` get its turns from `run-turns`.

**Files:** about 13 tests. **Size:** M, one file a commit. **Risk:** low. `show_lock_test` and `dark_contract_test` are safety tests: change the helper there, never an assertion, or leave them. **Held by:** `test_support/pipeline_test.clj` and each file's own tests. This is `2026-12-04` 09 P5 and `2026-12-13` 05 #10, still open. The table, the last-turn problem and `run-turns` are new.

### 4. `press-node!` presses 250 px away from the node it names
**Parallel concept · Med** · *Ran*

**Sites**
- Wrong: `ui_test/testfx.clj:438-451` (`fire-mouse!`, behind `press-node!`, `release-node!` and `mouse-click!`) and `:396-420` (`fire-modified-click!`, behind `modifier-click-node!`); `ui_test/cue_chain_list_test.clj:62` and `:225-245` build theirs the same way (*Read*)
- Right: `testfx.clj:453` (`fire-mouse-at!`), `:628` (`fire-double-click!`), `:642` (`fire-drag!`), `ui_test/show_editor.clj:40`, `ui_test/keyframe_lane.clj:24`

**What's there.** A new `MouseEvent`'s x and y are read as scene coordinates, and JavaFX converts them when the event is fired at a node. The first group passes coordinates local to the node, so its offset is taken off twice. I fired each at a 100 × 40 region at (300, 200), whose centre is (50, 20):

| Helper | The handler sees |
|---|---|
| `press-node!`, `release-node!`, `modifier-click-node!` | (-250, -180) |
| `fire-mouse-at!`, `fire-double-click!`, `fire-drag!` | (50, 20) |

`fire-double-click!` also marks its events as synthesized, and `input/pointer.clj:14` ignores those. A double-click fired at a pad would do nothing.

**What it costs.** Today's users of `press-node!` (the vibe pads, E-STOP, BLACKOUT, grid cells) look only at the event's type and button, so they pass. The first control that reads where it was pressed will fail its test for no visible reason, or pass one it shouldn't. That is probably why test files keep writing their own: outside `testfx.clj`, 15 files build a `MouseEvent` and 12 build a `KeyEvent`, a constructor of ten or more unnamed arguments.

**Fix.** One private `mouse-event` in `testfx.clj` that takes node-local x and y and named options (`:button :clicks :modifiers :synthesized?`), and does the conversion. Build the five fire helpers on it. Add `fire-key! [node code & {:keys [shift? alt? shortcut?]}]`, which knows which key the shortcut is. UI files move to them as they are touched. Leave the unit tests' bare events (`events/…`) apart: they never reach a node, so a one-line constructor is enough.

**Files:** `testfx.clj` first, then about 12 UI tests. **Size:** S, then M. **Risk:** low to medium: correct coordinates could change what a test hits, and a red one is worth reading. **Held by:** a row in `ui_test/testfx_test.clj` that each helper lands on the node's centre, then the UI suite.

### 5. Every seeded walk writes its own failure report, and one walk is never swept
**Parallel concept · Med** · *Read*, and *Ran* (`scripts/sweep-walks --list`)

**Sites**
- The same report of about ten lines (seed, how to run it again, problems, "shrunk to n steps", "which didn't fail again when replayed"): `vibes/engine_fuzz_test.clj:879`, `timeline/transport_walk_test.clj:450`, `state/history_walk_test.clj:382`, `events/trigger_walk_test.clj:836`, `services/chain_cache_walk_test.clj:258`, `dmx/edges_fuzz_test.clj:115`, `animation/safety_test.clj:206`, `animation/safety_as_before_test.clj:378`
- "Is this the same problem?", four times with three rules: `engine_fuzz_test.clj:875`, `trigger_walk_test.clj:832`, `transport_walk_test.clj:429`, `history_walk_test.clj:378`
- Seeds parsed by hand: `idn/driver_test.clj:60-64`, `idn/wire_property_test.clj:17-21`, `timeline/region_test.clj:91`

**What it costs**
- `region_test`'s walk reads only `REGION_FUZZ_SEED`. `scripts/sweep-walks` finds a walk by `walk/seeds` or `_SEEDS"`, so the nightly has never swept this one, and nothing says so. Seed 42 and 40 steps are all it gets.
- Finding 2 is one of these reports written slightly wrong.
- Several walks print only "seed 7" (`routing/zone_remap_test.clj:121`, `profiling/latency_test.clj:148`, `idn/frame_rules_test.clj:125`), so the reader has to look up the variable's name.

**Fix.** Add `walk/check` to `test_support/walk.clj`:

```clojure
(walk/check "TRANSPORT_FUZZ" [20261201 7 4242]
            {:walk walk :replay replay :same? same-kind?})
```

`:walk` takes a seed and returns nil or `{:steps :problems}`. `check` reads the seeds, shrinks, prints one report with the `<AREA>_SEED=` line, and always asserts on the first failure. Move the six walks shaped like that, and give the three hand-parsed ones `walk/seeds`. Teach `sweep-walks` to accept `walk/check` as well. Leave the generators and worlds apart: they have nothing in common but a random source. Leave the property tests that shrink one input inline; `check` would only add a layer there.

**Files:** `walk.clj`, about 9 tests, `scripts/sweep-walks` and its test. **Size:** M. **Risk:** low. Keep every default seed. A sweep of `region_test` may find a real fault, which is the point. **Held by:** `test_support/walk_test.clj`, with a row for a failure that doesn't replay. The hand-parsed seeds were `2026-12-22` 06 #11: its three are fixed, and these are three others.

### 6. The show clock's tests redefine globals because `tick!` takes no inputs and returns no reports
**Architecture · Med** · *Read*

**Module.** `src/laser_show/services/show_clock.clj:243-316` (`tick!`)

**What's there.** One function reads its inputs (app state, the CC store, three timecode decoders, CDJ positions, live edits), makes the tick, publishes it and dispatches the reports. Only the time is an argument. So `services/show_clock_test.clj` has 53 lines with `with-redefs`, far more than any other file; the next has 24. Two globals are most of it:
- `events/dispatch!`, to see or silence the reports;
- `timecode-hub/resolve-position`, at 17 places in that file and one each in `show_clock_replay_test.clj:58` and `frame_service_test.clj:989`.

Most of those timecode stand-ins return "stopped, MTC". The real function returns the same on fresh decoders (*Ran*), so they guard against a decoder another test left running.

**What it costs.** `with-redefs` changes the function for every thread. A stand-in left out sends reports to the live event agent, and a renamed or bypassed function makes one do nothing.

**Fix.** Split `tick!` in three: `read-inputs`, a `make-tick [inputs now-ns wall-ms]` that returns `{:snapshot :reports …}`, and the publish and dispatch. The tests of what a tick says call the middle one. Do this together with `07-output.md`'s finding that the clock and `offline_render.clj` build a tick twice: it is the same seam, and one change should serve both.

**Files:** `show_clock.clj`, its test, and what 07 lists. **Size:** M. **Risk:** medium: this is the per-tick path, so quote the allocation scorecard before and after. Publishing must stay where it is relative to the preview and the dark latch's release. **Held by:** `show_clock_test`, `rig_shows_test` and `sent_frames_golden_test`.

**Tried to refute.** `show-time/step` is already pure and well tested. What has no pure form is the part around it: routing, faders, status and vibe reports.

### 7. Five source readers and three baseline checks
**Reuse · Low** · *Read*

**Sites**
- Readers: `test_support/source_comments.clj:345-363`, `or_defaults_test.clj:19-37`, `animation/frame_array_test.clj:24-42`, `css/colour_literals_test.clj:94-109`, `css/controls_test.clj:28-41`. The first three are the same 19 lines. A sixth, `events/routing_contract_test.clj:19`, uses `tools.reader` because it needs line numbers.
- "This count only goes down": `or_defaults_test.clj:108`, `colour_literals_test.clj:143`, `controls_test.clj:81`, beside `reflection_check.clj:46`

**What differs.** The two css readers use `:read-cond :allow`, the rest `:preserve`. `controls_test` compares two maps with `=`, so its failure prints both whole, where the other two name the file and what to do.

**Fix.** A `test_support/source.clj` with `forms [path]`, `clj-files [dirs]` and `ratchet [found baseline file]`, which returns the messages. `source_comments.clj` keeps its rewriting code and takes the reader from there. Leave `reflection_check` and `routing_contract_test` apart.

**Could kondo do it?** No, for each. It doesn't see `;` comments, has no per-file allowance that shrinks, can't hook a field read such as `(.-a frame)`, and can't tell a colour string from any other. These tests are in the right place.

**Files:** 6. **Size:** S. **Risk:** low; each scanner has a table of examples that holds it.

### 8. Two modules give tests no way to read or empty what they hold
**Architecture · Low** · *Read*, and *Ran* for the leak

- **`animation/ilda_store.clj:19` (`files`).** Reached as `@#'store/files` in `test_support/ilda.clj:26`, `events/ilda_handlers_test.clj:97` and `:118`, and `animation/ilda_store_test.clj:14`. Its siblings have a public reset: `output-errors/clear!`, `live-edits/clear!`, `store/clear-continuous-values!`. It is also the one leak I found: `services/frame_service_test` leaves a file in the store for every later namespace.
- **`input/djlink.clj:72` (`!snapshot`).** Three test files make 21 references to 12 private vars, five of them to read `!snapshot` or `!simulated`. `positions` and `reset-positions!` are public; the snapshot beside them isn't.

**Fix.** `ilda-store/clear!`, and `with-empty-store` as a fixture in `frame_service_test`. For djlink, a public `snapshot` and `forget-heard!`. Have `djlink_test` feed decks through the listeners `make-listeners` returns, as `djlink_adapter_test` does, rather than through `heard-status!` and its siblings.

**Files:** 2 in `src/`, 6 tests. **Size:** S. **Risk:** low.

### 9. The file chooser and the drag start are stubbed by hand, eleven times
**Reuse · Low** · *Read*

- **Chooser**, seven times, each restarting the app inside a `with-redefs` of the effects map: `ui_test/preset_param_editor_test.clj:27`, `:61`, `ilda_export_test.clj:30`, `export_test.clj:51`, `timeline_editor_test.clj:1338`, `timeline_midi_import_test.clj:42`, `addons_settings_test.clj:145`.
- **Drag start**, four times, each redefining the private `open-dragboard!`: `grid_test.clj:213`, `cue_chain_list_test.clj:473`, `rig_strip_test.clj:156`, `timeline_editor_test.clj:783`. A shared `start-test-drag!` existed from 2026-12-12 and was deleted on 2026-12-28 (`39a3fd097`), while the four copies stayed.

**Fix.** `fixtures/start-choosing! [path]`, which starts the app with a chooser that answers `path` and returns an atom of what was asked. Bring back `start-test-drag!`, and this time move the four callers in the same commit. **Files:** `fixtures.clj`, `testfx.clj`, 9 tests. **Size:** S.

### Still open from earlier reviews

- **`2026-12-04` 09 § 1.3, private polls.** `wait/until` exists and 15 files use it. Seven non-UI copies remain, with limits from 2 to 5 s: `backend/streaming_engine_test.clj:121`, `backend/output_thumbnail_test.clj:53`, `input/devices_test.clj:41`, `input/djlink_test.clj:23`, `events/handlers/input_test.clj:820`, `output/addons_test.clj:75`, `output/lsps_receiver.clj:285`. Three UI files wrap `ui/wait-for!` to get false instead of a throw: `dialogs_test.clj:45`, `projectors_layout_test.clj:59`, `app_lifecycle_test.clj:311`. A `ui/comes?` would end those.
- **`2026-12-04` 09 D1 and P3, fixed sleeps.** 129 in 40 files today (142 then). The proposed ratchet was never built. `shows_tab_test.clj:357`, `:368` and `timeline_editor_test.clj:1059`, `:1084` are still the ones that plan says to delete.
- **`2026-12-22` 06 #9, two drag tests that pass without testing anything headless.** `grid_test.clj:734`, `timeline_editor_test.clj:757`.
- **`2026-12-03` 06 #17, `ui/visible?` ignores a hidden parent.** `testfx.clj:159`; its owner decision is 09 D2.

## 3. Looked at and left alone

- **Global state between tests.** About a dozen fixtures each reset a different few of the singletons. I ran 29 namespaces in one JVM and compared 15 pieces of global state after each: only the ILDA store changed (finding 8). One reset-everything fixture would hide which state a test touches.
- **Flaky tags.** No test has one. `build-and-test.yml` keeps the skip filters, which cost nothing.
- **`output/recording_driver.clj` against `idn-mock` and `output/lsps_receiver.clj`.** Three fakes for three contracts. The LSPS one shares no code with the sender on purpose.
- **Slow stand-ins that sleep** (`output_lifecycle_test`, `output_runtime_walk_test`, `recording_driver`). The sleep is the fault being tested.
- **`#'me/projector-frame`, 67 times.** The function is public now, so the `#'` isn't needed. Most are in safety tests, and changing them gains nothing.
- **Private view functions reached by unit tests** (`inspector`, `list-view`, `keyframe-panel`). They render one part without the window. Making them public would widen the views for no caller.
- **Same names, other ideas:** `random-frame` (10), `lit` (8), `pick` (9). Each is one or two lines, or shaped for its own property.
- **`test_support/grid.clj`'s many small functions.** They let tests name a cue by its slot now that cues have ids. 228 lines, and worth it.
- **Fixed-seed random loops outside `walk/seeds`** (38 lines). Most are pins or tables of data that must not vary.

## 4. For other areas

- **Output (07):** finding 6 and 07's double tick are one seam.
- **Tooling (10):** the safety stage's list has a seventh copy, `test_support/source_comments.clj:87-92`. It only exempts docstrings from the length cap, and lacks the names added since 2026-12-13.
- **Tooling (10):** `keyframe_lane.clj:67` works out "is this a Mac" by hand; finding 4's `fire-key!` removes it.
- **Animation (05):** `ilda-store/files` has no way to forget a file in `src/` either. I didn't check whether New or Open should.

## 5. Not read

- Most test bodies. I read `test_support/`, the runner, the fixtures, the fakes, `testfx.clj` and the seams above, and searched the rest.
- `perf/`, `warm_runner.clj`, `jar_smoke_test.clj`, `replays_test.clj` and `reflection_check.clj` past its report.
- The data in `test-resources/`, beyond listing it. The oracle files and goldens were not opened.
- The bodies of the walks' generators, and `idn/reference_test.clj`.
