# 06. Visual review artifacts

**Status:** Review, no decisions yet   **Last verified against:** `d37a9449` (master is 4 commits past `0bb4814d`)
**Verdict:** ADAPT   **Confidence:** Medium   **Effort if done:** S (≤ half a day)
**In one line:** Skip golden screenshots, HTML players and state graphs; add a contact sheet of each laser's frames across beats, drawn without the app, that agents look at and cite in the plan.

## 1. The idea, for this repo

Review pictures of behaviour, not diffs. Here no PRs carry them, and the window isn't the ground truth: a laser gets frames of `[x y r g b]` points. What fits is a picture of frames over time, made by the agent and named in the plan's as-built note, which is what the developer reads.

## 2. What already exists (file:line)

- **Failure screenshots:** `test/laser_show/ui_test/fixtures.clj:28-47`. CI uploads `test-results/` on failure, from the UI jobs only (`.github/workflows/build-and-test.yml:180-187`). The unit job uploads only the JAR.
- **Opt-in timeline tour:** `test/laser_show/ui_test/timeline_visual_test.clj:65-134` writes nine PNGs to `test-output/timeline/` and asserts nothing. No skill or instruction names `LASER_SHOW_VISUAL`, its plan link died in `2d1f8130`, and the PNGs on disk (Nov 11) show the editor before Shows ("Cell C3").
- **Agent screenshots:** plorer's `shot!` (`.agents/skills/plorer/SKILL.md:62-65`) and throwaway TestFX tours, cited in plans (`plans/2026-11-19-output-drivers/02-phases.md:444`, `plans/2026-11-19-zones/13-projectors-layout.md:106`), all gitignored. One success screenshot is committed for the README: `test-results/shows-library.png` (`f4086ea1`).
- **Pixel checks, no goldens:** `ui/node-pixels` (`test/laser_show/ui_test/testfx.clj:714-726`), e.g. `preview_test.clj:107-122`.
- **Golden point stream:** `test/laser_show/routing/legacy_shows_test.clj:119-136` plays six fixture shows through the show clock and compares every laser's frame at beats 0, 1.5 and 7.25 with `golden.edn`, hashed in 1/65536 steps (`:81-101`) because `Math/sin` differs between CPUs (`ad32952b`). A mismatch says a frame changed, not how.
- **Frame drawing:** `preview/draw-preview` (`src/laser_show/views/components/preview.clj:134-147`) draws on a JavaFX Canvas. Nothing draws a frame without JavaFX.
- **LLM vision harness:** `test/laser_show/ui_test/llm_agent.clj` (Gemini Flash-Lite or Ollama llava) and `cases/example_test.clj`, whose examples sit in a `(comment …)` block. One commit (`380ab3d5`, Oct 7). Its selectors `#effect-editor-btn` and `#bpm-slider` are gone from `src/`, and CI never runs it. The Nov 7 review said delete the driver, runner and examples, and keep `llm_agent.clj` only if wanted (`plans/2026-11-07-improvement-review/06-testing-build-tooling.md` F8, M3 step 3).

Checked by running: commit and merge counts, the selector grep, file dates, viewing the PNGs. From reading only: the reuse and headless claims in §4.

## 3. Evidence of need

- **No PRs.** 1,068 commits on master, 701 since Nov 1, 109 merges, none from a PR.
- **Review is already proofs, in text:** as-built notes with "deviations, tests, red-first results and verification" (`d298801b`), second-agent re-checks (`761b0e14`), the developer's live acceptance (`f4086ea1`).
- **Pictures find work here; assertions keep it.** The four-phase UX plan came from a plorer tour, `debug-output/ux-*.png` (`plans/2026-11-18-ux-improvements/00-overview.md:4`, at `2d1f8130^`); its filled-cell and hover fixes (`e2bce920`) are now colour assertions (`test/laser_show/ui_test/grid_test.clj:80-101`).
- **The gap is frames over time.** To see one frame, an agent mounts the app, triggers a cue and shoots the preview (`debug-output/p3_moving.clj`). Six zones docs (Z3–Z6, vibe Phase 8, Decimate) still owe the check on a real projector, and much of it is which laser draws what, when: "Alternate on one laser's halves, a Chase across three lasers, a Map cycle on the bar" (`plans/2026-11-19-zones/07-phase-z5-zone-patterns.md:605`). A lasers × beats sheet shows that before the hardware sitting, which then only has to judge the light.
- The checks in `plans/2026-11-25-manual-checks.md` all need equipment. No picture closes them.

## 4. Cost and risks here

- **Golden UI screenshots:** three OSes, fonts per OS (`src/laser_show/css/typography.clj:56`), the software renderer (`deps.edn:227-230`). Frames already drifted between CPUs; pixels drift more. One baseline per OS, re-approved on each runner image. Not worth it.
- **HTML player:** M effort, and the developer plays shows in the app. Nobody would open it.
- **State graph:** no state machine to draw it from. Playback is data (`[:playback :active-cues]`, `src/laser_show/timeline/playback.clj`). Drawn by hand, it goes stale.
- **Contact sheet:** about 40 lines. Reuse `draw-preview` on off-scene Canvases, snapshotted as `ui/screenshot!` does (`testfx.clj:700-712`), or port `draw-lines!` (`preview.clj:83-107`) to Java2D (`-Djava.awt.headless=true` is set, `deps.edn:230`). Nothing compares it, so nothing flakes. Risk: an agent glances and approves. It is evidence, not a test.

## 5. Recommendation

1. NEW `test/laser_show/test_support/contact_sheet.clj`: `(sheet! path rows)`, a row per laser plus the master view, a black cell per beat.
2. Make `legacy-shows-test/play` return frames before `digest`. On a mismatch, write `test-results/legacy-shows/<show>-<cell>.png`, and give the unit job the same `if: failure()` upload.
3. A REPL helper that sheets a cue on the current rig at 0, ¼ … 4 beats. An agent changing `src/laser_show/animation/`, `routing/`, `services/frame_service.clj` or an effect runs it, on master too for a before, reads both PNGs, and names them in the as-built note. The developer looks while reading the note.
4. Say this in `.github/copilot-instructions.md` and the `targeted-ui-testing` skill. Name the `LASER_SHOW_VISUAL` tour there and fix its plan link.
5. Delete the LLM harness: the coding agents read PNGs themselves (plorer `SKILL.md:65`). Move the README image from `test-results/` to `docs/`.

What would change my mind: PRs from other people (post the sheet there), or a reviewer who can't run the app (then the HTML player).

## 6. Overlaps

- Testing and golden data: `legacy_shows_test`, `node-pixels`.
- Dead tooling: the LLM harness.
- CI artifacts: the unit job's missing failure upload.
