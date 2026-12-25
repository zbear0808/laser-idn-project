# Ableton timeline: fixes from the pre-land review (ATF)

**Status:** In progress   **Last verified against:** b6c6bcfcf
**Depends on:** none   **Supersedes:** none

Three reviews of `ableton-timeline/qa1-qa3` are in this folder: `model.md` (M1–M13), `ui.md` (its B and S ids, written UI-B1, UI-S1), `structure.md` (S1–S19). This is the shared brief for the two lanes that fix them. The feature's contract is the finished plan: `git show origin/master:plans/2026-12-24-ableton-timeline/00-overview.md`, with every ★ chosen.

## Rulings

1. **Time commands** (M1, S1, UI-B2): Insert Silence, Delete, Copy, Paste and Duplicate Time carry Master automation and track and folder envelopes. A time clip holds the points; pasting puts them back.
2. **Region edits** (M11): copy, clear, paste, duplicate and move on a track's main lane carry that track's envelopes; a paste onto another track takes only the clips. A moved range keeps the values at both its edges.
3. **Length** (M2, UI-S1): a pass that writes Master points extends the show to its end, and `content-end` counts Master points.
4. **Retake** (M3): with no old point after the written span, the new end value holds.
5. **Still fader** (M4): writes its held value where the slot has points in the span; an untouched fader over an empty slot still writes nothing.
6. **Master curves** (M5) play as drawn, shapes included, through `param-curves/value-at`.
7. **Fixture** (M6): Morph is `[[4.0 0.5] [6.0 1.0]]`; put the 2.5x and 1.0 assertions back and re-record the golden.
8. **Simplify** (M7, S2, UI-S2): a new pure edit `{:edit :simplify :span [lo hi] :epsilon e}` of `automation/edit-points`, span in own beats. It thins runs of straight segments, keeps shaped points and never adds one. The model lane builds it; the editor lane's handler sends it.
9. **Deleted track** (M8): a fader role is never reported as dropped when its Master points were written.
10. **Hiding a lane** (S4, UI-S3): "−" hides a lane even with points, through a session-only `:hidden-lanes` view key; showing or automating it again unhides it. The header dot stays.
11. **Folder and grouped effects** (UI-B1, UI-S5) get lanes and dots as track effects do.
12. **Recording overlay** (UI-S4): with the Master lane shown, live fader curves draw on it; otherwise they stay on the armed track.
13. **Old format:** nothing reads `:param` items or a saved `:automation` item. Normal form drops both. Only the recording overlay's transient spans keep the type `:automation`.

## Lanes

| Lane | Branch | Owns | Items |
|---|---|---|---|
| model | `ableton-timeline/fix-model` | `src/laser_show/timeline/` but `layout.clj` and `editor_defaults.clj`; `animation/`; `services/`; `docs/RECORDED_SHOWS.md`; `test-resources/recorded-shows/`; their tests, `test/laser_show/perf/` and `test/laser_show/services/` | M1–M13, S3, S5–S9, S11 in these files; rulings 1–9, 13 |
| editor | `ableton-timeline/fix-editor` | `timeline/layout.clj`, `timeline/editor_defaults.clj`; `events/handlers/timeline*`; `subs/timeline.clj`; `views/`; `docs/VISUAL_EDITORS.md`; their tests and `test/laser_show/ui_test/` | UI-B1, UI-S3 to S5, UI-S7 and nits, S4, S8–S10, S12, S14–S17, S19 in these files; rulings 8 (handler), 10–12 |

Between lanes: the editor lane keeps calling `automation/driving` and `param-value-at` with today's arguments; the integrator drops spare ones after the merge. A test of time commands or Simplify through the UI goes red in the editor lane until the merge: write it, and list it in the as-built note. S13 and S18 are the integrator's.

Each lane follows `.opencode/agent/lane.md`, writes its as-built note to `as-built-<lane>.md` here, and says for each item: fixed (commit), or not and why. Pi agents are already in their worktree and can skip the `session_move` step.
