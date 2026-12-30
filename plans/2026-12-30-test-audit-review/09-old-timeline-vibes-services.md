# Test audit 09: older tests in timeline, vibes and services

**Status:** Review (2026-12-30)   **Last verified against:** 5af9f7a07 (`src/` and `test/` as at 120e3daba)

## 1. Summary

| | Tests | Lines (net) | CI seconds |
|---|---|---|---|
| Could go or shrink | **35 deleted, 11 shrunk** | **about 480** (blank lines not counted) | under 0.1 from the deletions |
| One slow test to shrink (F14) | 1 | 0 | about 2.6 of its 3.3 |

The area is 768 `deftest`s in 19,244 lines and 63.9 s of CI's unit run. **It is in good shape: about 2.5 % of its lines can go.** What is left over is mostly one rule checked again in the show clock, the handlers or the frame service after a pure test already had it.

**Read in full:** `recording`, `recording_boundary`, `recording_count_in`, `recording_property`, `recording_spans`, `recording_walk`, `param_recording`, `take_edits`, `takes`, `takes_walk`, `region`, `quantize`, `playback`, `shows`, `timecode`, `layout`, `automation`; all of `vibes/`; `show_clock`, `show_clock_replay`, `frame_service`, `chain_cache`, `export`, `audition`, `offline_render`, `cdj_follow`; and `events/recording_handlers_test`, for the layers.
**In part:** `model` (about two thirds), `transport_walk`, `chain_cache_walk`, `replay`, `frame_concatenation`.
**By name only:** `open_sweep` (a bad-value sweep, so out of bounds) and the files that are new (`keyframe_curves`, `poses`, `waves`, `marker`, `midi_import`, `warm_up`, `buffer_calibration`).

**How I checked:** 31 breaks in four runs of a scratch copy (509, 571, 535 and 10 tests), nothing deleted first, so each run shows whether the test that stays and the one that goes both turn red. **The runs saved one test I had marked for deletion** (§ 4, `tick-passes-wall-ms-and-faders-test`).

None of the tests below is in `added.txt`. The last review kept `engine_test` beside `engine_fuzz_test`, and `recording_test` beside its walk, as files. I name single examples only.

## 2. Findings, largest first

Paths are under `test/laser_show/`.

### F1. A pass's spans, checked by hand beside two walks: delete. High, *Ran*
- `timeline/recording_spans_test.clj:134-149` (`spans-are-the-items-the-pass-writes-test`) and its fixture `sp-section-7-2` (:69-99), used only there. **47 lines.** Kind: an example a walk covers.
- **Stays:** `spans-agree-with-pass-takes-test` and `spans-agree-up-to-the-fastest-tempo-test` (the same comparison on random passes), and `a-pass-is-drawn-until-it-is-written-test` (each span on the track the write uses). The exact beats of the same story are in `recording_test/pass-takes-two-tracks-test`.
- **Break:** a drawn pass ends half a beat early. The two walks and this test went red.

### F2. The audience's recorded answers: delete but for one row. High, *Ran*
- `vibes/library_test.clj:781-821` (`reach-case-answers`, `zone-stage-reach-answers-test`), 40 lines, **38 net**. Kind: a pin of a refactor that has landed ("pin where each zone-stage effect … reaches the audience").
- **Stays:** `reroute-to-the-crowd-is-audience-test`, `cue-steps-reach-is-audience-test`, `audience-fx-test`, `lint-reroute-rows-test`. Move the row "an effect id nobody registered reaches nothing" into the first. Keep `steps-case-answers`, which the next test uses.
- **Breaks:** a cue's Reroutes ignored; its steps ignored; an effect cell's first Reroute ignored. Each turned the pin and the tests that stay red.

### F3. Fader tests that repeat one rule through the clock: delete. High and Med, *Ran* in part
- `services/show_clock_test.clj:1430-1455` (`starter-and-unseen-slot-use-their-own-defaults-test`), **26 lines**. High, *Ran*. **Stays:** `faders_test/fader-values-follow-the-bindings-test` and `tick-inputs-share-one-lookup-test` (a stale slot), `cleared-fader-leaves-the-master-full-test` (at 0: dark), `relearned-fader-holds-its-default-until-it-moves-test` (a control not seen yet), `faders-share-the-ticks-input-test` (one read a tick). **Break:** the store's stale slot kept: both `faders_test` tests and this one red. The meter's words ("Intensity –") are then checked only in `ui_test/perform_test.clj:464`: don't cut both.
- `:1133-1146` (`undone-learn-leaves-the-master-full-test`), **14 lines**. Med, *Read*. The Master follows the macro map every tick. `events/handlers/input_test.clj:617` checks that Undo takes the learn out of the map, and `cleared-fader-…` that an empty map means full.

### F4. Capture's rules, again at the handler: delete. High, *Ran* in part
- `events/recording_handlers_test.clj:544-552` (`capture-playing-at-the-shows-beat-test`), `:579-586` (`capture-the-windows-end-test`), both *Ran*; `:572-577` (`capture-empty-window-test`), *Read*. **23 lines.** Kind: one rule at two layers, on the same presses.
- **Stays:** the tests of the same rules in `timeline/recording_test.clj` (`capture-playing-lands-at-the-shows-beat-test`, `capture-the-windows-end-test`, `capture-empty-window-test`). For the wiring: `capture-stopped-is-one-undo-step-test` and `capture-refused-while-recording-test` (a refusal becomes the notice).
- **Breaks:** Capture half a beat early while the show plays; no window at all. Both layers red each time.
- Also `:198-201` in `transport-stop-still-ends-the-session-test`, 4 lines: `blackout-keeps-the-pass-test` has the same three checks. Med, *Read*.

### F5. Three audience-group examples a walk covers: delete. Med, *Ran*
- `vibes/library_test.clj:99-104`, `:106-116`, `:118-127` (`crowd-laser-in-all-…`, `excluded-crowd-laser-…`, `crowd-laser-at-the-left-end-…`), **27 lines**.
- **Stays:** `audience-rule-matches-what-the-routing-reaches-test`, which compares the rule with the routing for 300 random rigs, and `audience-cell-test`, `a-crowd-ref-reaches-the-crowd-test` and `lint-names-the-automatic-group-and-its-scanner-test`.
- **Breaks:** All, Left and Right left out of the groups; All always in them. The walk went red both times, with the example each break concerns.
- `library.clj` isn't in AGENTS.md's safety list, but this rule keeps cues off the crowd, so name it in the commit.

### F6. A late input at a wrap, replayed through the clock: delete. High, *Ran*
- `timeline/recording_test.clj:1055-1079`, **25 lines**, 0.03 s. It is one walk seed (106) kept as a test.
- **Stays:** `stamp-examples-test` ("at a wrap: the closing pass", the row the last audit made of this rule), and `held-press-continues-test` for the hold that goes on into pass 2.
- **Break:** the closing pass never taken: both red. The walk stayed green on its three default seeds, so `stamp-examples-test` is what this cut leans on. Don't cut it.

### F7. Labels copied from `src/`: delete. High, *Read*
- `vibes/reactions_test.clj:226-238` (`each-template-says-what-it-is-test`) and `:37-38`, 15 lines; `vibes/library_test.clj:733-736` (`role-names-test`) and `:738-743` (`checklist-says-each-step-test`), 10. **25 lines.** Kind: restates a table; its own words are "a copy change edits this table".
- **Stays:** `views/vibes_desc_test/tap-menu-sections-name-their-role-test` (the role names and the HIT menu's words as shown), `every-template-is-valid-test`, and `subs/vibes_test` for the checklist's steps.

### F8. What plays, at a third layer: delete. High, *Ran*
- `timeline/takes_test.clj:41-63` (`plays?-examples-test` and its four items), 22 lines, 20 net; `services/frame_service_test.clj:813-825` (`lane-items-dont-play-test`, `without-lanes`), 12; `:839-842` (`audition-of-a-missing-take-is-ignored-test`), 4. **36 lines.**
- **Stays:** `model_test/playing-items-examples-test` (add the row "an FX item plays while `:fx?` isn't set"), `takes-walk-test` ("lanes changed what plays"), `audible-test`, and `auditioned-take-plays-instead-of-the-main-lane-test` for the render.
- **Breaks:** take lanes play too: the walk, `auditioned-take-…`, `lane-items-…` and `plays?-…` red. An audition of a take that's gone is kept: `playing-items-…`, `audible-test` and `audition-of-…` red.

### F9. Engine and watchdog examples the walks cover: delete. High, *Ran*

| Test | Lines | What stays | Break |
|---|---|---|---|
| `vibes/engine_test.clj:499-512` `same-input-same-output-test` | 14 | `engine-fuzz-test`, invariant 11; `hit-press-starts-a-pool-cue-test` for the seed | run ids made at random |
| `:856-862` `hit-skips-the-tap-when-the-setting-is-off-test` | 7 | `hit-press-starts-a-pool-cue-test` | the setting ignored |
| `:928-937` `hit-doesnt-tap-the-tempo-while-recording-test` | 10 | `recording-walk-test`, invariant 13, on all three default seeds | the tap sent while recording |
| `vibes/watchdog_test.clj:91-100` `released-once-test` | 10 | `engine-fuzz-test`, 07 invariant 5 (two of three seeds) | a report for an old press lets go of a new one |
| `:102-111` `other-roles-untouched-test` | 10 | the same invariant ("changed another role's hold") | a stuck HIT lets go of ACCENT |

**51 lines.** The rare-failure script ranks `released-once-test` too.

### F10. Two target-step tests on the clock: fold into one. High, *Ran*
- `services/show_clock_test.clj:1768-1783` (`tick-carries-each-cues-step-test`) checks what `target-steps-follow-the-clock-test` (:1289) does: the step by its cue, step 4 unwrapped, a rest. **14 lines net:** move its first check (nothing playing: no key) over.
- **Break:** the snapshot carries no steps: both red.

### F11. Preview data: delete. High, *Ran* in part
- `services/show_clock_test.clj:533-545` (`preview-zones-have-blanking-between-cues-test`), 13 lines, *Ran*. **Stays:** `test-zone-frames-multiple-cues-same-zone` and `preview-ref-frames-follow-ref-membership-test`. **Break:** a zone shows only its last cue: all three red. That the clock carries the preview is in `preview-is-built-after-the-engines-wake-test`.
- `services/frame_service_test.clj:75-80` (`test-cue-destinations-not-affected-by-preview-cells`), 6 lines. **It can't fail:** it changes app state, and `preview-data` takes only the cues.
- `:97-102`, `:118-121` (single active cue; zones match destinations), 10 lines, *Read*: rows of `preview-ref-frames-follow-ref-membership-test`.
- `:446-460` (`frame-keys-are-normal-targets-test`), 15 lines, Med, *Read*. **Stays:** `union-target-is-one-key-test`, written the same day for the same key, and `routing/targets_test/normal-form-test`.
- **44 lines.**

### F12. The show clock's other repeats. *Ran* where marked

| Where | What | Lines | Stays |
|---|---|---|---|
| `services/show_clock_test.clj:1186-1217` | shrink: the 250 ms interval and the report handled twice. High, *Ran* (no interval) | 14 | `show_time_test/due-reports-keeps-separate-memories-test`, and `vibe-report-is-sent-once-per-interval-test` for the memory between ticks |
| `:1457-1486` | shrink `audition-reaches-only-the-edited-show-test` to its first block. Med, *Read* | 14 | `shows_test/audition-at-test` |
| `:489-497` | delete `edited-cells-name-a-shows-key-test`, a private fn. High, *Ran* (the show's key left out) | 9 | `edited-cue-names-its-heaviest-item-test` |
| `:791-796` | delete `timecode-status-reaches-app-state-test`. Low, *Read* | 6 | `each-source-reaches-the-chase-test`, `status-is-sent-only-when-it-changes-test` |
| `:1648-1649` | drop the check that can't fail (§ 3) | 2 | `the-engines-read-app-state-not-the-live-state-test` |

**45 lines.**

### F13. Small ones

| Where | What | Lines | |
|---|---|---|---|
| `timeline/recording_test.clj:749-758`, `:688-691` | `pass-boundaries-test`: "Record refuses" is `punch-that-could-record-nothing-is-refused-test`, as its own text says; "a seek is a jump" is a row of `recording_boundary_test`, and stayed green when the clock ignored seeks | 14 | High, *Ran* |
| `services/show_clock_replay_test.clj:239-251` | `live-master-caps-a-replayed-show-test`. `live-master-caps-a-dimmed-replay-test` has the same case with the FX set on. Break: the Master dropped with the FX set: both red. It limits light, so say so in the commit | 13 | Med, *Ran* |
| `timeline/playback_test.clj:7-37` | three tests of `clip-timing-ctx`: one table | 10 | Med, *Read* |
| `services/cdj_follow_test.clj:154-161` | `positions-are-read-at-the-tick-test` repeats the first test's "100 ms on". Break: a deck's position stands still: both red | 8 | High, *Ran* |
| `timeline/shows_test.clj:578-593` and others | one bad start through six callers: keep two; also `rows`' argument list, and that Clojure's `sort` throws | 8 | Med, *Ran* (the start) |
| `timeline/take_edits_test.clj:447-455`, `:429-432` | labels with no logic; deleting a track deletes its clips (`model_test/delete-tracks-deletes-clips-test`) | 9 | Med, *Read* |
| `timeline/model_test.clj:91` | "the zone ops are gone": a test of something removed | 1 | High, *Read* |

**63 lines.**

### F14. `fader-spans-keep-to-what-is-in-view-test`: shrink for time. Med, *Read*
`timeline/recording_spans_test.clj:690-726`, **3.3 s**, the area's third slowest test that isn't a sweep or a walk. It checks 100 random views of one 36,000-sample pass, and for each pixel column scans every point. 20 views keep all four zooms and save about 2.6 s.

## 3. Broken or missing tests

**Can't fail**
1. `frame_service_test/test-cue-destinations-not-affected-by-preview-cells` (F11).
2. `show_clock_test.clj:1648`, "the engines' inputs come from app state, not the live state". The only live edit is a cue's angle, which `engine-inputs` never reads, so the live state would give an equal map. `the-engines-read-app-state-not-the-live-state-test` does it right, with a calibration edit and `identical?`.

**Weaker than it says**

3. `region_test/no-overlap-invariant-region-walk-test` (:90) isn't swept. It reads only `REGION_FUZZ_SEED`, and `scripts/sweep-walks` looks for `walk/seeds` or `*_SEEDS`, so `nightly.yml` has only ever run seed 42, for 40 steps. It also checks nothing but overlap. Use `walk/seeds` and `walk/shrink`, and add the six commands it leaves out (paste, consolidate, insert silence, and delete, duplicate and paste time).
4. The spans walks compare `pass-spans` with `pass-takes`, which now share one fold (`fold-entry`). A wrong fold is wrong in both. The independent check is `recording_test`'s worked examples and the recording walk: keep both.

**Missing:** no gap worth a new test. `recording-walk-test` missed F6's break on its default seeds; adding seed 106 to them would catch it without a new test.

## 4. Keeps that look like bloat

- `show_clock_test/tick-passes-wall-ms-and-faders-test`: I meant to cut it. With the wall clock taken out of the step's inputs no other of the 571 tests in that run went red for it.
- `recording_test/pass-boundaries-test`, the other rows: the only runs of Punch, loops and count-ins through the real clock.
- `recording_test/a-voice-never-starts-before-its-last-ended-test` and `capture-takes-what-came-after-the-last-tick-test`: one walk seed each, but at the pure layer, with exact beats.
- `take_edits_test/add-take-examples-test` (20 rows): the takes walk checks invariants; these name what is kept and where.
- `library_test/group-only-laser-is-an-audience-laser-test`: a virtual projector only in the crowd group, which the walk's rigs don't have.
- `show_clock_test`'s New and Open tests (faders, timecode): one is the store, the other the chase's owner.
- `show_clock_replay_test/fader-1-has-the-last-word-over-live-colours-test` beside `frame_service_test/a-master-cell-runs-last-test`: the show's own curve, and the live fader.
- `chain_cache_test`, `preset-memo-*`: they check that a hit happens; the walk, that it draws the same.
- `param_recording_test` beside `write-pass-writes-param-curves-test` and `loop-passes-write-their-touches-test`: the rule, then one run through the clock.
- `rotation_test` and `watchdog_test`'s "allocates nothing": counts, not timings.

## 5. Why they were written

Shares are of the 480 lines.

| Kind | Share | Where it came from |
|---|---|---|
| One rule at two or three layers, or once per caller (F3, F4, F8, F10 to F13) | about 50 % | `90bf7039b` (Capture, written with both layers' tests in one commit), `1ff68126d`, `69b22182b` and `eb516966b` (two commits' step tests on one day), `0faa18cac` (one test for each way to lose a fader) |
| Examples beside a walk (F1, F5, F6, F9) | about 30 % | `7d5e15306`, `12023eb4e`, `9177b1e35`, `5b597742b`; `d11110745` kept a walk's failing seed as a test after fixing it |
| A pin whose refactor landed (F2) | about 8 % | `372d832cf`, just before the refactor it was for (`f75208cb2`, the same day). The planning guide asks for such pins; nothing said when they go |
| Labels restated (F7) | about 5 % | `51ada979c`, because a review asked for "tables that pin the words" |
| Can't fail | about 2 % | `f04875e0b` kept a test of a filter after deleting the filter |

**Since `f389dcbe6`:** nothing here is newer. The commits since then that touched these older files added to them without copying a rule I could find, so in this area "What earns a test" and "One rule, one layer" look followed. All five kinds are already covered by those two rules.

**Two gaps in the wording:**
- "A walk that catches a bug keeps its seed in the walk's default seeds, not as a test of its own; a pure row is added only if the default seeds still miss it." F6 is the case.
- "A walk takes its seeds from `walk/seeds`." AGENTS.md describes the `_SEED` and `_SEEDS` variables but doesn't require the helper, and the nightly sweep skips a walk without them.
