# Bug classes reviewers keep finding (agent tooling T10)

## Status

Plan, not built. Branch `agent-tooling/bug-classes-plan`, base master `6cc63379`. Tier 1: one NEW test namespace and the small app fixes it needs to go green. No safety-stage file is touched; one optional item needs the owner's yes.

## Problem and evidence

The corpus is the subagent sessions in the opencode DB (read-only) that ran in this project's directories and mention "review" in their title or brief: **279 sessions**, 272 with a final report. FINDINGS.md's "161" came from a narrower filter. I matched each class by keyword, then read every hit to count the distinct real bugs. Keyword counts overstate a class: most hits are a reviewer writing "checked: X is fine".

| Class | Keyword hits | Real findings (read) | Sessions | Fixed on master? |
|---|---|---|---|---|
| A throw in the per-tick path darkens every laser | 41 | 5 | ses_dc2c3afadffe (review 03 #2: a string tempo stops the clock), ses_dc1636c61ffe (text `:timeline/tc-start`), ses_dc172c7acffe (`(long lo)` on `##Inf` in the routing), ses_dc0edfd1bffe (an odd-length caps list), ses_dc0edb592ffe (a `:keyframes` that isn't a collection) | yes, all 5 |
| NaN or Inf gets past a guard | 22 | 7 | ses_dc1726e5bffe (`(pos? ##Inf)`, the rekordbox BPM), ses_dbdddc9dfffe (`number?` lets `##NaN` into automation), ses_dc2c4d363ffe (the inspector stores NaN), ses_df61143d0ffe, ses_dc7430440ffe, ses_dc172c7acffe, ses_dc0edb592ffe | yes (`rekordbox/apply.clj:26`, `timeline/replay.clj:140`, `timeline/model.clj:1544`, `output/scan_rate.clj:19`) |
| An assertion that can never fail, or uses the fn under test as its oracle | 13 | 8 | ses_dc742d7e1ffe, ses_dbebba820ffe, ses_dbf18fed5ffe, ses_dc0ed6d0dffe, ses_dc0edd7eaffe, ses_dc14adf8effe, ses_dc0d2db7bffe, ses_dc14bdb73ffe | yes (spot-checked 4) |
| File > New or Open misses some state | 22 | 2 | ses_df53db162ffe (11-23: a Learn started before New binds into the new show), ses_dbde556edffe (12-04: Capture breaks after New or Open, because reset-session reset `:next-seq` while the clock's runtime kept its stamps) | yes |
| A UI assertion without `ui/wait-for!` | 10 | 1 | ses_dbeb93115ffe (fixed at `test/laser_show/ui_test/timeline_editor_test.clj:1240`) | yes |
| "Missing test for a case" | — | broad | — | too broad to tool. I found no pattern that a check could look for. |

The problem is recent and current. Every NaN and per-tick finding is dated 12-02 to 12-04 (the improvement-review lanes and the performance-recording lanes). The review-then-fix loop works: every finding I checked was real and is fixed. The cost is the round trip: a fix commit plus a re-review for each finding. A catcher earns its place only if it finds these before review, and finds them on master today.

## Current behaviour

- **The clock's contract:** `services/show_clock.clj:244-256` (`routing-step`) and `:271-291` (`cycle-step`) each catch their own throw ("a bad edit can't stop the clock"). So does `render-cue`'s frame generation at `:93-99`. `show-time/step`, which `tick!` calls at `:325`, has a per-run catch (review 03). The fallback is `run-clock`'s catch at `:385`. A throw that reaches it skips `publish!` (`:336`), the snapshot goes stale, and every engine goes dark after 250 ms.
  - `frame-service/cue-render` (`show_clock.clj:91`) is outside `render-cue`'s try.
  - `status-step` (`:204`) and `vibe-step` (`:258`) run after `publish!` with no catch.
- **What catches bad values today:**
  - `test/laser_show/timeline/transport_walk_test.clj:367,415` (`:malform`) has four hand-picked bad fields: tempo text, loop start nil, tc-start text, anchor text. They were added after the reviews.
  - `test/laser_show/animation/registry_property_test.clj` gives effects only in-range parameters.
  - `test/laser_show/test_support/walk.clj:14` (`seeds`) and `:35` (`shrink`) are the shared walk helpers.
  - Nothing opens a show whose numbers are bad and then plays it.
- **Finite helpers:**
  - `src/` has 8 named helpers: `animation/cue_timing.clj:40` `finite` (public), `events/helpers.clj:35` `finite-number?` (public), `timeline/model.clj:414` `finite?`, `:1114` `finite-span`, `:1544` `finite-numbers?`, `timeline/replay.clj:140` `finite-point?`, and `animation/safety.clj:49` `finite-number?` and `:257` `finite-point?` (both in the safety stage).
  - Another 22 lines repeat `(and (number? x) (Double/isFinite (double x)))` inline. 3 of them are in safety-stage files.
- **New/Open:** `state/persistent.clj:299` `reset-session` is a hand-kept list of what New and Open reset.
- **UI waits:** `test/laser_show/ui_test/testfx.clj:190` `wait-for!`. The `assert-*!` helpers wait (`:716-742`), except `assert-no-node!` (`:744`).

## Prototype and results

Scripts are in `~/oc-history-analysis/proto/bug-classes/`: `extract.py`, `corpus.py` and `classes.py` (the corpus), `sexp.py` (a small Clojure reader), `nanlint.py`, `waitlint3.py`, `sweep.clj` and `open_sweep_test.clj`. I ran them on master `6cc63379`. Each JVM went through `jvm-slot.sh`.

1. **Open sweep (dynamic; the winner): `open_sweep_test.clj`, about 70 lines.**
   - **What it does:** the fixture is the starter show (`state/templates.clj`), `test-resources/recorded-shows/replay-show.edn` and a 3-laser rig (`test_support/rigs.clj:20`). It finds every number in `persistent/project-files` (`state/persistent.clj:237`) and keeps one per path shape, which gives 84 leaves. Each one becomes `##NaN`, `##Inf`, `"7"` or nil, which makes 336 cases. Each case is opened through `apply-loaded-project` (`:363`), the grid cues and the show are played, and `show-clock/tick!` runs 4 times.
   - **Cost:** 4.2 s for the whole sweep.
   - **Findings:** 6 cases on master throw out of `tick!`, at 4 code sites. There are 0 false positives: each is an uncaught throw, which breaks the clock's own contract.

     | Saved value | Throws at | Effect |
     |---|---|---|
     | `project-metadata.edn [:timing :bpm] "7"` | `animation/show_time.clj:682` `(double (or (ex/bpm state) 120.0))` | not published: every laser dark |
     | a show's `:loop :start "7"` or `:loop :duration "7"` | `services/frame_service.clj:231-232` `wrap-into-loop`, via `cue-render` outside `render-cue`'s try | not published: every laser dark |
     | a clip's `:fx/beat-offset "7"` | `timeline/replay.clj:185`, via the same `cue-render` | not published: every laser dark |
     | `[:timing :bpm] ##NaN` or `##Inf` | `services/show_clock.clj:221` `(mod NaN 4.0)` in `status-step` | published, but every tick throws after it, so reports, the status and `vibe-step` (the stuck-key watchdog) never run |

   - **Earlier sweep over all 221 leaves × NaN/Inf/text (`sweep.clj`, 663 cases):** the same throws, nothing new. Rig-owned numbers gave none. 63 cases put non-finite numbers into rendered frames, but the safety stage's sanitizer drops them by design, so I don't count them as bugs. Open stores NaN anywhere: 380 of the 442 NaN/Inf cases.
   - **Hindsight:** run before review, it would have caught 2 of the 5 historical per-tick findings: the string tempo and the text tc-start (the second needs a timecode show in the fixture). The other three came from driver descriptors and collection shapes, not from saved numbers.
2. **Static NaN lint (`nanlint.py`: `number?` or `pos?` whose enclosing form has no finite check):**
   - **Hits:** 284 in `src/`; 91 in `timeline/`, `rekordbox/` and `routing/`.
   - **Hand-judged sample:** I judged every third scoped hit, 31 in all. About 3 look plausible; about 25 are counts, internal times or values already normalized upstream.
   - **Result:** more than 75 % false positives. Don't build.
3. **Unwaited UI assertion lint (`waitlint3.py`: an `is` after an interaction with no wait, flush or deref in between):**
   - **Hits:** 98 raw, 20 after refinement, across 10 files.
   - **True positives:** 1 likely: `test/laser_show/ui_test/cue_chain_list_test.clj:107` checks `enabled?` right after `click!`.
   - **False positives:** the other 19. 9 are deliberate checks that nothing changed, which `wait-for!` can't express; the rest are synchronous JavaFX effects such as focus, drag-over pseudo-classes and context menus.
   - **Result:** with 1 real finding in 279 reports, don't build.
4. **Never-fail assertions:** all 8 findings are semantic: "true by construction", "the fn under test as its own oracle", "passes through another path". No lint pattern fits any of them. Mutation testing would catch some, but no tool exists in `deps.edn` and its cost is high. Don't build.
5. **New/Open:** 2 real bugs, both fixed, each with a different mechanism. A registry test of state keys would not have caught the Capture bug, which was an over-reset against a runtime atom. Don't build.

## Critique and bloat check

- **The sweep:**
  - It is one test file of about 70 lines. It reuses `apply-loaded-project`, `tick!` and the fixtures that already exist, and adds no helper to `walk.clj`.
  - It is deterministic and exhaustive over the fixture, so it needs no seeds and no shrinker: the failure names the saved path and the value.
  - It covers only what the fixture holds. A new saved field is covered once `replay-show.edn` or the starter show carries it. That gap is real, and it's why the AGENTS.md line below asks for it.
  - It does not cover add-on driver descriptors or wrong-shaped collections. Extending it to collection shapes would add cases that mostly hit `checked-project-files` refusals. Leave that out until a finding says otherwise.
  - At 4.2 s it adds noticeably to the unit tier. Untagged, it runs everywhere. If the owner prefers, the alternative is to run 1 of the 4 values per leaf, rotating by `walk/seeds`, for about 1 s.
- **Fixing the 4 sites, not the test, is the work.** The test lands red first (planning guide: "write the failing test first"), then the fixes. Without them the test is just a failing test.
- **Finite helper consolidation is a cleanup, not a catcher.** None of the 7 NaN findings came from two helpers disagreeing. All 7 came from a guard that used `number?` or `pos?` alone. A shared `finite?` makes the right check one word, which matters only if the AGENTS.md line points at it. I keep it optional (item 5).
- **Agents will use only what AGENTS.md or a skill points at.** One AGENTS.md line, plus a checklist in the reviewer agent definition (T4). Nothing else.

## Verdict

**Build smaller.** Build the open sweep, the 4 fixes it needs, and one AGENTS.md line. Don't build: the static NaN lint (>75 % false positives), the wait-for lint (1 true positive in 20), a never-fail or mutation tool, or a New/Open state registry. The owner may choose to do the finite-helper consolidation as a cleanup.

## Final plan

Files, and roughly how much changes in each:

| File | Change |
|---|---|
| **NEW** `test/laser_show/services/open_sweep_test.clj` | about 70 lines: the prototype, plus a timecode show (`:timeline/chase :mtc :timeline/tc-start 3600.0`) and a CDJ show (`:show/anchor-ms`) in the fixture, as in `transport_walk_test.clj:106-109`. It also asserts that `output-errors/snapshot` (`backend/output_errors.clj:105`) holds no `[:show-clock]` or `[:routing]` key, since both of those darken everything. |
| `src/laser_show/services/show_clock.clj` | about 4 lines: `render-cue` (`:90`) calls `cue-render` inside its try, so a bad clip or loop costs only its own cue. `status-step` and `vibe-step` each get the catch-and-report that `cycle-step` has (`:289-291`), under `[:show-clock-status]` and `[:vibe-step]` (**NEW** error keys). |
| BPM on Open (owner picks, D-1) | a) `state/persistent.clj:390` (beside the shows' normalize) puts `[:timing :bpm]` through `cue-timing/finite` (`animation/cue_timing.clj:40`), falling back to `domains/default-bpm` (`state/domains.clj:23`). That is one line, but it touches a saved file's load (tier-2 list item 1). b) `ex/bpm` (`state/extractors.clj:90`) returns only a finite positive BPM. That changes 12 callers' input, but 15 direct `get-in` reads stay as they are. ★ a. |
| `test/laser_show/ui_test/cue_chain_list_test.clj:107` | wrap in `ui/wait-for!` (1 line, the lint's only true positive) |
| `AGENTS.md`, Testing | +1 line (below) |

Steps:
1. Add `open_sweep_test.clj` and see it red: the 6 cases above.
2. `render-cue`: `cue-render` inside the try. Three of the cases (loop and beat-offset) go green.
3. The BPM per D-1. The remaining three go green. The `status-step` and `vibe-step` catches go in too, as a backstop.
4. Run the related unit tests: `clj -M:mac-arm:test -n laser-show.services.open-sweep-test`, `-n laser-show.services.show-clock-test`, `-n laser-show.services.show-clock-replay-test`, `-n laser-show.timeline.transport-walk-test`, and `persistent`.
5. Compare frame contact sheets before and after (AGENTS.md "Frames": `frame_service` call path). Expect identical sheets: only bad values change.

Acceptance:
- `every-saved-number-made-bad-keeps-the-clock-running-test` passes. Reverting step 2 or step 3 makes it fail and name the saved path.
- The existing show-clock and walk tests stay green.

The AGENTS.md line, under Testing:
> **Bad values:** a number from a show, a file or a device can be `##NaN`, `##Inf` or text; `number?` and `pos?` let the first two through. Read it with `cue-timing/finite`. `laser-show.services.open-sweep-test` opens every saved number made bad and fails if a tick throws: a new saved field goes into its fixture (or `replay-show.edn`).

Reviewer checklist, for T4's reviewer agent definition (5 lines, not in AGENTS.md):
- a bad saved value (NaN, Inf, text) on a per-tick path: does it throw outside a per-cue or per-stage catch?
- a guard with `number?` or `pos?` on a value from a file or device;
- for each new assertion, name the source change that would make it fail;
- new session or runtime state: what do New, Open and undo do to it, including runtime atoms such as `show-time/!runtime`?
- a UI check after an interaction outside `ui/wait-for!`, and a check that nothing changed done with a bare `is` where `holds-for!` belongs.

**Optional (owner's choice, item 5):** finite-helper cleanup.
- `common/util.clj` gets **NEW** `finite` (moved from `cue_timing.clj:40`, which keeps an alias or has its 3 callers updated) and `finite?`. They replace `events/helpers.clj:35`, `timeline/model.clj:414,1114,1544` and `timeline/replay.clj:140`, and the inline copies in the files touched anyway. Net about −15 lines.
- `animation/safety.clj:49,257`, `idn/frame_rules.clj:10` and `events/safety_guard.clj:181` are safety-stage files. They stay unless the owner says yes, and need a `Safety-reviewed:` trailer if he does.
- The hot paths (`animation/effects/points.clj:45`, `animation/fit_guard.clj:33`) stay as they are: no speed claim, and no reason to touch the scorecard.

## Alternatives considered

- **A kondo hook flagging `pos?` or `number?` guards in `timeline/`, `rekordbox/`, `state/migration`, `routing/`:** measured at 91 hits with more than 75 % false positives. Rejected.
- **A seeded walk feeding NaN and Inf into timeline ops:** `timeline/model.clj:1544` (`finite-numbers?`) already refuses any op with a non-finite top-level number, and the 12-04 probes found nothing (ses_dbebba820ffe). The open sweep covers the path that is still open: saved files. Rejected for now.
- **A generic `:malform` step in `walk.clj` that every walk opts into:** it adds randomness where an exhaustive sweep over saved paths is cheaper and has no flakes. Revisit if a finding comes from events rather than files.
- **A must-fail or mutation helper:** 8 findings, all semantic; no Clojure mutation tool in `deps.edn`; equivalent mutants are the known cost. Rejected. The reviewer checklist's "name the change that would make it fail" line costs nothing.
- **A runtime-state registry plus a New/Open reset test:** 2 bugs in 3 weeks, and the registry would have missed one of them. Rejected.
- **A kondo hook for unwaited UI assertions:** 1 true positive in 20 hits. Rejected; fix the one.

## Interfaces with other topics

- **agent-defs (T4):** carries the 5-line reviewer checklist above in its reviewer definition. A lane-implementer definition with "see the test fail first" covers the never-fail class better than any tool.
- **skills (T11):** owns AGENTS.md lines that come from the owner's repeats. The "Bad values" line here is a bug-class rule, not a repeat. If T11 rewrites the Testing section, it should keep it.
- **test-output (T5):** the sweep logs an INFO "recovered after N failures" line per case (resources/logback.xml). T5's quiet test logging takes care of that noise.
- **machine-load (T6):** none. The sweep is a 4 s unit test, not a timing test.

## Owner questions

- D-1: normalize the BPM on Open (★, touches `persistent.clj`'s load path), or in `ex/bpm`?
- Item 5: do the finite-helper cleanup now? And may it include the safety-stage helpers?
- Should the sweep run every value (4.2 s), or one value per leaf rotated by seed (about 1 s)?
