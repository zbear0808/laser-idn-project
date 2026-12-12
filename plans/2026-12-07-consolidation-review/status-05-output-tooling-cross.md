# Status 05 · 08: output/tooling and cross-cutting, at HEAD

**Status:** Review (2026-12-11)   **Last verified against:** `6eaa118f` (origin/master `60f1626e` + the status brief)
**Reviewer:** read-only. *Ran:* `rg`, `git log`/`git log -S`, `wc`, `du`, `clj -M .agents/skills/next-plan/plans_check.clj`, `clj -M:callgraph dead`, `scripts/lanes`. No tests, no kondo. Paths are under `src/laser_show/` unless they start with `test/`, `dev/`, `docs/`, `plans/`, `prompts/`, `.github/`, `java/`, `deps.edn` or `build.clj`.
**Scope:** `05-output-tooling.md` F1–F13, `08-cross-cutting.md` F1–F10, their verify files (`verify-d.md` § 05, `verify-b.md` § 02 F5 + 08 F2, `verify-f.md`), and the `00-overview.md` § 3 items tagged 05 or 08.

## 1. Summary

Of the 23 findings, 5 are done or gone, 6 are partly done and 12 are still open. Done: the JFR trim (05 F1, `467f7c44`, through the dead-code plan's F-6 ★), `experiments/` (05 F2 / 08 F4, `360f4cb6`; `modulation_diagnostics` went in `725ab8e8`), the finished plans (08 F1, `b03807a5`, all but F1b) and the dead-var hand-off (08 F10, by the dead-code track D0–D2). Other work took parts of four more. Legacy removal dropped the add-on `:api` marker (`7a1f115d`), which ends 05 F11's and F13's API-version copies. The shrink review deleted IDN fragmentation (`d444f398`), which takes half of 05 F10. The dead-code track removed most of 02 F5 / 08 F2's extractors (`3c52f52c`).

What's left at HEAD: about **175 src lines** (≈100 in 05, ≈75 in 08), **~12 Java**, **~185 YAML/EDN** (one new 28-line duplicate alias included), **~1,150–2,100 doc and prompt lines**, **1,065 plan lines** (F1b) and **9.1 MB of PNG**. Most of the non-src saving waits on five owner questions that were never answered (Q3, Q6–Q9). The src items need no answer: they're small, and two of them need the scorecard.

## 2. Findings at HEAD

| Id | Status | Evidence | Open saving | Waits on |
|---|---|---|---|---|
| 05 F1 JFR layer | **done** (option A, plus `start-recording!`/`dump-recording!` per F-6 ★) | `467f7c44`: `profiling/jfr_profiler.clj` 420 → 171 lines, the 8 `dev/user.clj` wrappers gone, baseline entry gone; `docs/PROFILING.md:41-56` and `QUICKSTART.md:113-121` updated | 0 (option B would take ~130 more, but F-6 chose (a)) | — |
| 05 F2 `experiments/` | **done** | `360f4cb6`; no `experiments` hit in AGENTS.md, the skills or `reflection-baseline.edn` | 0 | — |
| 05 F3 effects time always 0 | **still open** | `services/show_clock.clj:103-104` pass `:effects-time-us 0`; `:146-147` publish `:avg-base-us`/`:avg-effects-us`; `profiling/frame_profiler.clj:30-31` `!profiler-enabled` is still `(atom true)`, with no writer; `:45` re-checks the queue type; `:91-98`, `:113-114` compute and return the split; `views/status_bar.clj:112-114`, `:125-130` show "Base" and "Effects"; `java/laser_show/profiling/FrameGenerationEvent.java:21-31`, `:49-55`; `jfr_profiler.clj:92-94`, `:111-113`, `:163-167` | ~30 Clojure (profiler ~15, show_clock 2, status bar ~6, jfr ~6), ~12 Java, ~6 test | **Q3** (the status bar's visible change); 01 agrees to the `status_bar.clj` edit |
| 05 F4 CI setup ×5 | **still open** | `build-and-test.yml:49-72`, `:168-190`, `:266-288`; `commit-trailers.yml:117-137`; `release.yml:48-67` (plus `:151-155`, a Java-only sixth); Java `'25'` is written 4× and `env.JAVA_VERSION` once (`release.yml:12`); CLI `'1.12.4.1582'` 5× | ~45 YAML | nothing (CI run on the branch) |
| 05 F5 `release.yml` dead steps | **still open** | `release.yml:13` `GRAALVM_VERSION`; `:69-73`, `:78-81` hand-run Xvfb (`build-and-test.yml:316` uses `xvfb-run -a`); `:96-101` disabled stub; `:157-166`, `:208-212` icon checks; `:83-86` echo/ls | ~30 YAML | nothing (`workflow_dispatch`) |
| 05 F6 dead `deps.edn` keys | **still open** | `deps.edn:3-4` `:java-src-paths`; `:92` `hawk/hawk`; `:206-209`, `:233-236` `:exec-fn`/`:exec-args` (the `:test-integration` copy went with `fec237b8`) | ~12 EDN | nothing |
| 05 F7 JavaFX flags ×9 | **still open** (now ×8) | `deps.edn:38-40`, `:49-51`, `:125-127`, `:187-189`, `:214-216`, `:242-244`, `:295-297`, `:312-314`; `:repl`'s profiler flags `:55-61` repeat `:dev`'s `:82-88`; the receiver comment is copied 4× (`:197-199`, `:224-226`, `:249-251`, `:319-321`) | ~26 EDN (−24 + 12, −5, −9) | nothing; update `deps.edn:115` and `QUICKSTART.md:91` with it |
| **NEW** `:test-all` = `:test` | **new copy** | since `fec237b8` dropped the integration suite, `deps.edn:212-238` matches `:test` `:185-211` line for line (`diff` shows only the alias name). It's used by `README.md:262`, `test/laser_show/test_runner.clj:2` and `encoder_wire_test.clj:108` (`(<= 5 …)`, which goes to 4) | ~28 EDN, ~2 doc | nothing |
| 05 F8 PR-only CI | **still open** | `ai-code-review.yml` (37 lines, `on: pull_request` `:4`); `build-and-test.yml:16-18`, `:35` (the PR half of the concurrency comment); `commit-trailers.yml:15`, `:38-39` | ~45 YAML | **Q9** |
| 05 F9 `output-errors/guarded` | **still open** | no `guarded` in `backend/output_errors.clj`. 11 sites: `show_clock.clj:85`, `:185`, `:203`, `:215`, `:227`, `:305`; `frame_service.clj:194`, `:321`, `:423`; `multi_engine.clj:98`, `:205`. Out of scope: `animation/effects.clj:298`, `:413`, `:462`; `events/core.clj:702`. `multi_engine.clj:124` is `guard-safety`: leave it | ~25 src | the scorecard and a contact sheet; `zmr-followups/perf` (item 4, next on the machine) edits `animation/effects.clj` |
| 05 F10 IDN packet tail | **partly gone** | `d444f398` deleted `fragmentation.clj` with its two copies. Left: `idn/stream.clj:308-313` and `:335-340` (copy-out ×2, `run! write-point!` ×2). `write-point!` is now internal-only (callgraph). `encode_as_before_test` is gone (`98348200`) | ~8 src | the scorecard's `encode` line; pins are `reference_test`, `encoder_wire_test`, `wire_property_test` |
| 05 F11 `addons.clj` copies | **partly gone** | the API-version copy is gone (`7a1f115d`: no `:api`, no `api-version`). Left: the loader swap, `addons.clj:202-222` vs `output/driver.clj:423-436`; the status closure ×2 `:301`, `:321`; the jar checks ×2 `:304-305`, `:408` | ~10 src | nothing |
| 05 F12 `dev/user.clj` | **partly** (`save-state-debug!` is no longer a plain pass-through) | `37660021` made the wrapper pass the debug dir (`dev/user.clj:224-239`), so it stays. The cljfx.dev fallback is still written 5× (`:169-179`, `:189-191`, `:205-207`). The speculative style watch is still there, `:62-132`. The three namespace-discovery copies are `dev/user.clj:64-82`, `css/reload.clj:18-28` and `dev/reload.clj:57-70` | ~15 dev (Strong), +~70 dev (Speculative), ~15 cross-area | the owner's REPL habits, for the style watch; 01 for `css/reload` |
| 05 F13 literal copies | **partly gone** | `:api 1` is gone (`7a1f115d`). Left: the scan-rate caps ×2, `idn/driver.clj:177-179` and `output/lsps.clj:225-227` (naming the map once moves no value); `build.clj:33-36` vs `:69-72` `b/javac`; `frame_service.clj:59-79` `get-active-global-effects`' `(empty? except)` branch | ~10 src | nothing (scorecard only if a speed claim is made) |
| 08 F1 finished plans | **done** except F1b | `b03807a5` (−14,239 lines, links pinned `@e842569c`; it took perf-recording 02/03/04 too). `2026-12-07-repo-deslop/` is gone | F1b: 1,065 plan lines | owner (F1b) |
| 08 F1b `2026-11-19-zones-needs/` | **still open, and staler** | Draft requirements for zones, which `60f1626e` removed (groups only). `08-rig-setup-ux-future.md` (Future, 288 lines) names zones 15×. `00-README.md:3`'s `zones-ux` link is still dead | 1,065 (or 777 if `08-…` stays) | owner |
| 08 F2 one-line extractors | **partly done** (02's item) | `3c52f52c` deleted the dead subs and their extractors: `preview-config`, `beat-index`, `link-bpm`, `project-file`, `link-connected?`. Left in `state/extractors.clj`: `window-config :22`, `grid-size :56`, `active-tab :62`, `clipboard :65`, `dialogs :68`, `project :96`, `project-dirty? :99`, plus private parents. **Newly dead:** `projectors :71` and `projectors-items :77` (since `11d68932`), `streaming-data :83` (since `3d3554b7`), per `callgraph dead` `none` | ~35 src (~10 of it dead now) | 02's status file owns it |
| 08 F3 mockup PNGs | **still open** | `plans/2026-11-21-live-performance-ux/mockups/`: 28 html/png pairs, 9.1 MB (`du`) | 9.1 MB, 0 lines | **Q6** |
| 08 F4 namespaces nothing loads | **done** | `360f4cb6` (experiments), `725ab8e8` (`modulation_diagnostics`) | 0 | — |
| 08 F5 text helpers in a view ns | **still open** | `count-text` copies: `events/handlers/zone_groups.clj:80` `plural`, `routing/zone_patterns.clj:276`, `timeline/recording.clj:1200`, `events/handlers/rekordbox_import.clj:175`, `views/tabs/shows.clj:52`, `views/tabs/zones.clj:277`. `owners-text` ×2: `zone_groups.clj:111`, `views/dialogs/rig_report.clj:109`. `number-text` ×2: `routing/zone_patterns.clj:154`, `views/components/zone_pattern_editor.clj:45`. `addon-title` ×2: `subs.clj:1003`, `events/handlers/addons.clj:40`. The regex ×2: `events/handlers/shows.clj:228-232`, `timeline/shows.clj:373-374`. The `zone_maps` site went with `60f1626e` | ~30 src | nothing. `recording.clj` is in `param-automation/p2`'s diff (a different line) |
| 08 F6 `CLJFX_STATE_MANAGEMENT.md` | **still open** | `docs/CLJFX_STATE_MANAGEMENT.md` is still 710 lines, §1 at `:3-25`; `docs/STALE_CLOSURES.md:85-126` | ~590–726 doc | **Q8** |
| 08 F7 `prompts/` | **still open** | the files are unchanged: `prompts/scripts/refactor_clojure.py` (364), `requirements.txt` (5), `refactor-clojure-file.md` (123), `review-code.md` (10), `calva-repl-driven-dev.md` (796). The references to drop with them: `test/laser_show/docs_test.clj:28`, `.opencode/commands/doc-audit.md:24`, `.github/workflows/build-and-test.yml:11`, `.agents/skills/integrate/SKILL.md:58` | 502 (1,298 with Calva) | **Q7** |
| 08 F8 run commands ×4 | **still open, and staler** | `README.md:244-312` (Testing), `:306` "Test Suite is pretty bad", `:313-317` Current Work; `docs/MACOS_SETUP.md:160-238`, whose `:199` still says "Unit & Integration Tests"; `QUICKSTART.md:134` still names "integration" tests (the suite went in `fec237b8`) | ~50–70 doc | nothing (tech-debt/07 edits `README.md`/`MACOS_SETUP.md` too) |
| 08 F9 clamp/finite copies | **still open** | `timeline/layout.clj:281` `clamp`; `views/components/safety_editor.clj:46` `clamp1`; `timeline/replay.clj:118` `clamp01`; `animation/fit_guard.clj:29-34` `clamped`; `vibes/rotation.clj:27-30` `setting` (a hand-made finite check); `events/helpers.clj:23-26` `finite-number?`. Safety stage, report only: `animation/safety.clj:44`, `idn/frame_rules.clj` | ~12 src | `param-automation/p2` has `layout.clj` and `replay.clj` in its diff; fit_guard needs the scorecard |
| 08 F10 dead-var hand-off | **done** | dead-code track D0–D2 (`12-dead-code-plan.md`, as-built notes). `callgraph dead` now lists only kept seams (class C), djlink_sim (a dev tool), and the three newly dead extractors in 08 F2's row (`subscription-cache/put` is a false positive from its `deftype`) | 0 | — |

**Overview § 3 items tagged 05/08:**
- Phase 0 #4 (plan_links): done in `b03807a5`.
- Phase 1: the finished plans, `experiments/` and the JFR item are done. The PNGs (Q6), `prompts/` (Q7), the docs (Q8), the `deps.edn` keys and flags, `:effects-time-us` (Q3), and `release.yml`/CI/PR (Q9) are open.
- Phase 2: the shared text-helpers commit (08 F5) is open. The "Output/tooling ~30" item is now ~35: F11 ~10, F12 ~15, F13 ~10.
- Phase 4: `output-errors/guarded` is open. The IDN writers are partly gone (~8 left).

**New copies since the review, in scope:** `:test-all` (above). Three newly dead extractors (08 F2). The docs left stale by the integration-suite deletion (08 F8). `show_clock.clj`'s snapshot `:render-us` (`3d3554b7`) is a second reading of the same `render-ns` that F3's single `:render-us` sample would use.

## 3. Still worth doing (ranked by saving / risk)

1. **`deps.edn` cleanup: F6, F7 and the `:test-all` duplicate.** About 66 EDN lines. Effort S, risk low.
   - Drop `:java-src-paths`, `hawk` and the two `:exec-*` blocks.
   - Delete `:test-all`, or make it the one copy if the owner wants the name. Fix `README.md:262`, `test_runner.clj:2` and `encoder_wire_test.clj:108` (`(<= 4 …)`).
   - Move the three JavaFX flags into `:win`/`:mac`/`:mac-arm`/`:linux`, cut `:repl` to `allowAttachSelf`, and keep one receiver comment.
   - Pins: `encoder-wire-test`, `docs-test`, then the branch's CI run.
2. **CI: F4 and F5.** About 75 YAML lines. Effort S, risk low.
   - NEW `.github/actions/setup-clojure/action.yml`, with input `cache-key`.
   - Five call sites. The Java version goes in once (`release.yml`'s `JAVA_VERSION` too).
   - In `release.yml`: delete `GRAALVM_VERSION`, the stub, the hand-run Xvfb (use `xvfb-run -a`), the icon checks and the narration.
   - Check with `gh workflow run build-and-test.yml --ref` and a Release `workflow_dispatch`.
3. **Text helpers, one homes commit (08 F5).** About 30 src. Effort S, risk low.
   - `count-text` and `whole-long` → `common/util.clj`, beside `and-list :180`.
   - `owners-text` → `routing/refs.clj`.
   - `addon-title` → `output/driver.clj`.
   - `timeline/shows/parse-number` made public, called from `events/handlers/shows.clj:228`.
   - One public `number-text` in `routing/zone_patterns.clj`.
   - Tests: the `zone-groups-handlers`, `addons-handlers` and `shows-handlers` tests, `routing.zone-patterns-test` and the `ui-test.rig-report-test`.
4. **The small output copies (05 F11, F13, F12 Strong).** About 35 src/dev. Effort S, risk low.
   - `driver/with-context-loader [loader f]`, used by `with-loader` and `addons/resolve-drivers`.
   - One private `status-of` and one `jar-problem` in `addons.clj`.
   - `stream/scan-rate-capabilities`, used by both driver maps (the values don't move).
   - One private `javac!` in `build.clj`.
   - One `into` in `get-active-global-effects`.
   - One `cljfx-dev` helper in `dev/user.clj`.
   - Tests: `output.addons-test`, `output.driver-test`, `output.lsps-test`, `idn.driver-test`, `services.frame-service-test`, the headless `addons-settings-test`, and the dev-mode CI step.
5. **Effects time (05 F3), after Q3.** About 30 Clojure and 12 Java. Effort S, risk low but visible.
   - Record one render time.
   - Delete `!profiler-enabled` and the queue check.
   - Drop "Base"/"Effects" from `status_bar.clj:112-114`.
   - Give the JFR event one field.
   - Tests: `show_clock_test.clj:637-640`, `status_bar_test.clj:76-84`, `streaming_status_test.clj:103`, `frame_profiler_test`.
6. **Docs and prompts (08 F6, F7, F8), after Q7 and Q8.** About 1,150–2,100 lines. Effort S, risk none.
   - Fix the stale "integration" lines (`MACOS_SETUP.md:199`, `QUICKSTART.md:134`) now: they need no Q.
   - `docs-test` pins the anchors and the aliases.
7. **PR-only CI (05 F8), after Q9.** About 45 YAML lines. Effort S.
8. **Extractors (08 F2):** belongs to 02's status file. The three now-dead vars, `extractors.clj:71-84`, can go today.
9. **Phase 4, with evidence:**
   - 05 F9 `guarded` (~25, M). It runs after `zmr-followups/perf`, since both edit the per-tick path in `animation/effects.clj` and the machine has to be quiet for the scorecard.
   - 05 F10 (~8, S).
   - 08 F9's fit_guard (S).
   - 08 F9's `layout`/`replay` clamps wait for `param-automation/p2` to land.
10. **Plans and PNGs: F1b after the owner, F3 after Q6.**

## 4. Owner questions for this area

**Still open, restated for today:**
- **Q3.** The status bar's "Effects" always reads 0 µs, and "Base" always equals the total. (a) ★ Remove both, and record one render time. (b) Measure the effects for real.
- **Q6.** 28 mockup PNGs (9.1 MB) in `plans/2026-11-21-live-performance-ux/mockups/` are rebuilt from their HTML by `render.sh` (macOS Chrome only, and not byte-identical). (a) ★ Delete them. (b) Keep them.
- **Q7.** `prompts/`: a Bedrock batch-refactor script, a generic review prompt, and a refactor prompt that contradicts the no-comments rule. (a) ★ Delete those three (−502) and keep the Calva prompt. (b) Delete it all (−1,298).
- **Q8.** `docs/CLJFX_STATE_MANAGEMENT.md` lines 27–710 are a generic tutorial whose async patterns write state from futures. (a) ★ Cut it to §1, the anchor ten links use. (b) Keep it.
- **Q9.** `ai-code-review.yml` and the `pull_request` triggers serve PRs, which this repo doesn't take. (a) ★ Delete them. (b) Keep them for outside contributors.
- **New (F1b).** `plans/2026-11-19-zones-needs/` is the Draft requirements for the zone system, and zones are now removed. (a) ★ Delete the folder. (b) Keep `08-rig-setup-ux-future.md` as a top-level Future plan, re-read against groups-only.

**Moot:**
- **Q2 (JFR):** answered as the dead-code plan's F-6 (all ★) and built in `467f7c44`.
- **Q1:** it no longer gates 05 F10, since `encode_as_before_test` went in `98348200`. What's left of Q1 isn't this area's.
