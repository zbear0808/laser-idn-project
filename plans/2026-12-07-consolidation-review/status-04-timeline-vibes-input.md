# Status 04 (timeline / vibes / input): where the consolidation review stands

**Read at:** `60f1626e` (origin/master), worktree `consolidation-status`, branch `consolidation-status/review`. **Method:** *Read* each finding's code at HEAD. *Ran* `rg`/`grep` for every symbol, `wc -l`, `git log -S`/`git log 998732ea..HEAD -- <path>`, `scripts/lanes`, and a diff of each running lane against origin/master. No tests or kondo: nothing here needed them. Paths are under `src/laser_show/` unless they start with `test/` or `plans/`.

## 1. Summary

Area 04's three biggest deletion findings are done, all in the dead-code track (wave 1 and wave 3). They are the router cut (#1, `510af989`: `input/router.clj` went from 243 to 79 lines, `router_test` from 196 to 66), the input status setters (#3, `2fc44fba`, `44593116`, `dbbad0d7`: `midi.clj` went from 197 to 156, `osc.clj` from 219 to 166, and Link's queries are gone) and the dead vars (#16, `5a110bb3`, `889eda4e`). Q5 was answered ★ through the dead-code plan's D-6, so it's moot. Nothing regressed. Nothing else in this file was touched: the 13 copies and folds that are left (#2, #4–#15, #17) are all **still open**, with the same shape they had at `998732ea`, at new line numbers. **Open saving at HEAD: about 115 src lines in the small items, plus 80–110 src (and 0–150 test) if #2's double fold is merged, so about 195–225 src in all.** The timeline-ui split moved the view sites for #6 into `timeline/toolbar.clj` and `inspector.clj`; param automation P1 added only two inline `(double (:timeline/start …))` reads (`timeline/automation.clj:204-205`, #11's kind).

## 2. Table

Lines are net src lines at HEAD, counted by hand from the ranges cited (with blank lines, minus what the new shared fn adds).

| Id | Status | Evidence at HEAD | Open saving | Waits on |
|---|---|---|---|---|
| #1 router API | **done** | `510af989` (D1, Q5/D-6 ★); `input/router.clj` is 79 lines: `register-global-handler!` `:18`, `unregister-handler!` `:26`, `clear-handlers!` `:31`, learn slot `:37-52`, `dispatch!` `:66`; `matches?` gone | 0 | — |
| #2 recording double fold | open | `pass-takes` `timeline/recording.clj:1036-1137` (docstring `:1046-1048` still says to change it with `sp-step`); `carry-of` `:1012-1013`; `sp-*` `:1267-1452`, with `sp-carry` `:1375` and `sp-cut` `:1382`; the `:carry` literal `:1134`; `test/…/recording_spans_test.clj` is still 697 lines, compare tests `:286`, `:289`. The file is 1,742 lines | src 80–110, test 0–150 (L) | survey-followups item 1 (Proposed), whose first step is shrink-review 02 F0's spans split; `param-automation/p2` has uncommitted edits in `recording.clj` |
| #3 status setters | **done** | `2fc44fba` (MIDI, OSC setters and both `initial-state`s), `44593116` (Link sync toggle and queries), `dbbad0d7` (osc `enable`/`disable`), `765a566a` (`osc/enabled?`); none of the names is left in `input/` | 0 | — |
| #4 OSC default table | open | `input/osc.clj:16-54` (36 entries; the grid is 2 rows × 8); one reader, `events/handlers/input.clj:220` | ~20 | the owner's taste (see § 4, Q-A) |
| #5 chase predicates ×2 | open | `timeline/shows.clj:111-118` (private `follows-mtc?`, `follows-djlink?`, `chased?`) and `timeline/playback.clj:79-95` (`chases-mtc?`, `chases-djlink?`, `chases?`); 25 `playback/chases*` sites in 8 files (was 34 in 14) | ~9 | nothing |
| #6 locked tempo | open | `cue-timing/tempo (:timeline/tempo-bpm …)` in scope: `shows.clj:140`, `playback.clj:29`, `recording.clj:359`, `timecode.clj:110`; outside: `views/…/timeline/toolbar.clj:85`, `:265`, `inspector.clj:362`, `subs.clj:2386` (and two `sub-val` forms, `subs.clj:2347`, `:2366`); chains `playback/cue-bpm` `:24-30`, `timecode.clj:105-115`, `shows/duration-s` `:316` | ~6 | nothing (the view half is 01's) |
| #7 press predicate | open | `triggers/bindings.clj:31-41` (`pressed?`, `released?`); `input/router.clj:62`, `input/learn.clj:62`, `events/handlers/input_mapper.clj:72-75`, `:80`; 9 `bindings/pressed?`/`released?` calls in `events/handlers/triggers.clj` | ~5–8 | tech-debt/03 P1 moves `input_mapper` to `input/mapper.clj` (Proposed): land the two together, or this one first |
| #8 pulse roles | open | the triple at `animation/pulses.clj:32-33` (private `any-of`), `vibes/watchdog.clj:39`, `vibes/engine.clj:153`, `:586`, `timeline/recording.clj:94`, `timeline/replay.clj:35` (as a set), `vibes/reactions.clj:242` (`:any`, which the review didn't list); "is a pulse held" at `vibes/rotation.clj:37-43` and `vibes/watchdog.clj:43-45` | ~8 | the scorecard (`rotation/due` allocates nothing); `param-automation/p2` edits `replay.clj` and `recording.clj` |
| #9 the two refusals | open | `refusal` `recording.clj:363-374` and `capture-refusal` `:1597-1609`; `off-tempo` `:357` and `stage-effect-on?` `:354` are already shared (that predates the review; `0cbc4f56` only renamed the zone check) | ~8 | survey-followups item 2 |
| #10 log append ×2 | open | `capture-always` `recording.clj:313-321` and `capture` `:342-349` | ~6 | survey-followups item 2 |
| #11 clip readers | open | `model/clip-start` and `clip-length` `timeline/model.clj:195-203`; 21 `(double (clip-start/clip-end …))` in `model.clj`; 18 `model/clip-start`/`clip-length` calls (6 in `layout.clj`, 11 in views, 1 in `playback.clj`); `takes/start-of` and `end-of` `takes.clj:38-48` | ~8 | `param-automation/p2` edits `layout.clj` and `model.clj` (it touches `layout.clj:500`) |
| #12 take numbering | open | `take-number` `recording.clj:1139-1141` and `:1151`, which do what `takes/next-take-name` (`takes.clj:231-240`) does | ~5 | do it before or inside #2 |
| #13 `mark?` ×2 | open | `timeline/layout.clj:450-452`, `timeline/model.clj:844-845`; `takes/mark-types` `takes.clj:30-33` | ~4 | nothing |
| #14 `janitor.clj` | open | `triggers/janitor.clj` (6 lines); called only at `vibes/watchdog.clj:60`, `:80` (require `:28`); `AGENTS.md:39` says "expiry" | ~4 and one file | nothing |
| #15 chase loops ×2 | open | `apply-chase` `timeline/playback.clj:167-190`, `apply-djlink-chase` `:219-242`: the same `reduce-kv` and `cond` | ~8 | the scorecard (it runs on the 60 Hz show tick) |
| #16 dead vars | **done** | `5a110bb3` (`recording?`, `replay/sources`), `889eda4e` (`learn-attempt/learning-target`) | 0 | — |
| #17 device-owner wrappers | open | `run-request!` `input/devices.clj:171-177`, `input/djlink.clj:487-493` (Link's `run-connect!` `link.clj:379-386` dispatches in its catch); `submit!`'s closed branch `devices.clj:179-194`, `djlink.clj:495-519`, `link.clj` `connect!` `:388-403`; the same `open!` at `devices.clj:196`, `djlink.clj:521`, `link.clj:405`; the same "close, then `worker/stop!` with a warning" in each `release!` (shrink 05 noted this fourth copy) | ~15–20 | tech-debt/08 phase A (Proposed, not built) |
| § 4 (08): `time.clj` `bpm->ms-per-beat`, `ms->beats` | **gone** | nothing in `src` defines or calls them | 0 | — |
| § 4 (08): `subs/midi-channel-filter` | **gone** | not in `subs.clj` | 0 | — |
| 00 § 3 Phase 1: `recording?`, `replay/sources` | **done** | as #16 | 0 | — |
| 00 § 3 Phase 2 (04): router, setters, small copies | router and setters **done**; of the small copies (~50), `janitor`, the press predicate, pulse roles, chase predicates, locked tempo and take naming are all open | as above | ~40 | as above |
| 00 § 3 Phase 4 (04): chase loops, double fold | open | #15, #2 | ~8 + 80–110 | the scorecard; survey-followups item 1 |

**New copies since `998732ea`.** These are small:
- `timeline/automation.clj:204-205` reads `(double (:timeline/start it))` twice, which is `takes/start-of` (#11's kind). It came with param automation P1 (`b79b66be`).
- The #6 view sites moved into the timeline-ui files (`toolbar.clj:85`, `:265`); they are not new copies.
- `vibes/reactions.clj:242`'s `[:hit :accent :flash]` was already there at `998732ea`; the review missed it.

## 3. Still worth doing (ranked by saving / risk)

1. **#17, one `worker/submit!`, plus `open!` and `release!`'s stop** (M, ~15–20). Build it as tech-debt/08 phase A's "one helper", not on its own. Files: `common/worker.clj`, `input/{devices,djlink,link}.clj`. Tests: `devices-test`, `djlink-test`, `link-test`, `common.worker-test`, and the output-runtime walk, since it uses `common.worker`. Phase D (beat-link) stays outside this.
2. **#4, generate the OSC table** (S, ~20, if Q-A ★). Steps: a pin `(= old-literal generated)`; three `for`s plus the XY and transport literals; then drop the pin. Files: `input/osc.clj`. Tests: `osc-test`, `events.handlers.input-test`.
3. **Small copies in one branch, one commit each** (S, ~45 in all, low risk):
   - #5: move `chases-mtc?`, `chases-djlink?` and `chases?` into `timeline/shows.clj` and delete its private copies; rename the 25 sites. Tests: `playback-test`, `shows-test`, `show-time-test`, `transport-walk-test`.
   - #14: make `expired?` private in `watchdog.clj`, delete `triggers/janitor.clj`, and drop "expiry" from AGENTS.md's `triggers/` row. Test: `watchdog-test`.
   - #13: one `takes/mark?` that absorbs `mark-types`. Tests: `model-test`, `layout-test`.
   - #6: `model/locked-tempo` for the four in-scope sites; the four view and subs sites go to area 01. Tests: `playback-test`, `shows-test`, `timecode-test`.
   - #7: `input-events/press?`/`release?` replace `bindings/pressed?`/`released?` and the three inline copies. Tests: `triggers-test`, `input-mapper-test`, `trigger-walk-test`.
4. **#8, `pulses/pulse-roles` and an allocation-free `any-held?`** (S, ~8). This one needs care: `rotation-test/due-allocates-nothing-when-idle-test` must stay green, and the scorecard should be quoted. Files: `animation/pulses.clj` (area 03's), `vibes/{watchdog,rotation,engine,reactions}.clj`, `timeline/{recording,replay}.clj`. Wait for `param-automation/p2` to land, since it touches `recording.clj` and `replay.clj`.
5. **#11, the clip readers** (S–M, ~8). Delete `clip-start` and `clip-length`; model and layout use `takes/start-of`/`end-of`; views read the keys. Do it after `param-automation/p2` lands, since it edits the same `layout.clj` and `model.clj` lines.
6. **#12, #9, #10 in `recording.clj`** (S, ~19). Do #12 any time. Do #9 and #10 with survey-followups item 2.
7. **#15, one `chase-cues`** (S, ~8). It needs the scorecard before and after, because it is on the 60 Hz path.
8. **#2, one pass fold** (L, 80–110 src, 0–150 test). Do it after shrink 02 F0's spans split (`recording_spans.clj`) and #12. The steps are as in `04-timeline-vibes-input.md` § 3 "Larger", with the scorecard for `draw-passes`. It has the most saving and the most risk, and the recording walk is the integrator's 200-seed sweep.

## 4. Questions

**Now moot:**
- **Q5** (the router's extras). The owner answered ★ through `12-dead-code-plan.md` D-6, and it was built in `510af989`; tech-debt/03's header records this.
- No other question in § 5 (Q1–Q4, Q6–Q13) is about area 04.

**Still open for this area, in today's terms.** None of these is one of § 5's questions; the review left them as notes inside findings.

- **Q-A. The OSC "Load defaults" table** (04 #4). Settings' *Load defaults* fills in 36 OSC addresses (eight faders, four TouchOSC faders, two XY pads, a 2×8 note grid, six transport buttons), and they are written out one per line. (a) ★ Build them from three short loops, pinned once against today's list, so nothing on stage changes; −20 lines, and a new grid row is one number. (b) Keep the literal list, which is easier to scan by eye. Blocks #4 only.
- **Q-B. A rekordbox import's tempo comparison** (04 #6, `rekordbox/apply.clj:53`). The import dialog compares the show's locked tempo with the track's without checking for a bad value, so a show with an unreadable tempo shows a nonsense difference; it can't throw on stage. (a) ★ Leave it; it's only a dialog hint. (b) Read it with the same `locked-tempo` reader as the rest, so a bad value reads as "no locked tempo". Blocks nothing.

Reply all ★, or name the ids you'd change.

**Related, owned elsewhere:** survey-followups Q1 (the MIDI listeners' missing `:enabled?`) is an input question, but it belongs to that plan.

**Running lanes that overlap:**
- `param-automation/p2` (uncommitted) edits `timeline/{automation,layout,model,recording,replay}.clj`. It overlaps #2, #8, #11, #12 and #13: let it land first.
- `zmr-followups/reach` edits `vibes/library.clj`, which no open item here touches.
- `protocols/plan` is plans only.
