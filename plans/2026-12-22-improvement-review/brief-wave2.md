# Wave 2: shared brief for the lanes

Base: `improvement-review/wave2` (master at `ab1d477f`). Each lane is `improvement-review/w2-<lane>` in `../laser-idn-worktrees/improvement-review-w2-<lane>`.

Read first: `00-overview.md` §§ 3 to 5, then the finding and proposal each item names in its area file. The findings were read at `853fac6b`, before wave 1: re-check each citation at HEAD, and skip with a reason what no longer holds. Every D here is answered with its ★.

| Lane | Items | Owns |
|---|---|---|
| inputs | 1.9 (02 #3, Q2); 1.17 (05 #5, M2; D9 A) | `state/` settings, `app.clj`, `input/`, `vibes/watchdog.clj`, `events/handlers/input.clj`, `events/handlers/timing.clj`, their settings views |
| clips | 2.4 (03 #2, M1; D4 A) | `timeline/playback.clj`, `timeline/replay.clj`, `animation/show_time.clj`, `animation/cue_timing.clj`, `services/` |
| discovery | 2.3 (04 #9, M4); 2.6's shared-output warning only (04 #5, M3 step 1) | `idn/hello.clj`, `output/discovery.clj` and what calls it, `routing/rig_check.clj` and its row |
| keyframes | 3.4 (01 #10, #11, L1; D16 A, D17 A) | the keyframe views and handlers, `state/history.clj`, the keyframe keys in `state/domains.clj` and `state/persistent.clj` |
| tooling | 0.4 (06 M1 as verify-d changed it); 0.5 (06 L1; D14 A) | `.github/`, `scripts/`, the `verify-safety-stage` skill |

- Tiers (planning guide): 1.9 changes a saved file, so write its contract (the settings.edn keys, with an EDN example, and the test that pins them) in your as-built note before the code. 2.4 starts with a brief of 40 lines or fewer in the as-built note: what a clip's time is after a tempo change, a pause, a seek, a loop wrap and a timecode jump, as input and output examples.
- No migrations or readers for old files.
- Out of this wave: refusing a broadcast host (D10), and D11 and D12: they are the safety wave's. No lane edits the safety stage.
- `output-lifecycle-fixes` is being built in another session: don't touch `backend/streaming_engine.clj`, `backend/output_runtime.clj` or the `verify-output-lifecycle` skill.
- 2.4 changes frames: a contact sheet before and after. Quote the allocation scorecard before and after if a per-tick path changes.
- `state/domains.clj` is shared by inputs and keyframes: each touches only its own keys.
- What needs hardware goes in `plans/2026-11-25-manual-checks.md`.
- As-built note: `plans/2026-12-22-improvement-review/as-built-w2-<lane>.md`. Don't edit the overview.
- Never use `git stash`: every worktree shares it.
