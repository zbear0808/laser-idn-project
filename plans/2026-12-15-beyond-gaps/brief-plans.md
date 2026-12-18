# Brief: plans for the BEYOND feature gaps (shared context)

Six planners each write one plan for a gap that a BEYOND 5.8 comparison found: something the app can't do, and that today's features can't reasonably reproduce. The comparison and its gap list are in [00-overview.md](00-overview.md). Each planner's own brief gives its gap, its plan path and where to start.

## Where

- Worktree `/Users/zubair/Documents/github/laser-idn-worktrees/beyond-gaps-plans`, branch `beyond-gaps/plans`, at `113fbdec` (origin/master). Your shell starts somewhere else: `cd` into the worktree for every command, or use absolute paths. Check `git -C <worktree> rev-parse --show-toplevel` and `git -C <worktree> branch --show-current` first; stop and report if either differs.
- Write only the files under your own plan folder. Don't commit, branch, stash or check out anything: the integrator commits every plan together. Scratch probes go under `/tmp/beyond-gaps-<your-slug>/`, never in the repo.

## Rules (read these first, in full)

1. `AGENTS.md` at the worktree root. Its rules bind you even though your harness loaded a different repo's `AGENTS.md`.
2. `.agents/rules/planning-guide.md`: the tier, the template and rules 1–13. Every existing namespace, fn, event key, effect key and state path gets a `file:line` at `113fbdec`. Anything new is **NEW**. Current behaviour and root cause come before the design. State placement, events and effects, data examples with invariants, named test vars, *Alternatives considered*, and *Questions for the owner* (ids, 2–4 options with their costs, one ★ with the reason, and what each blocks). End the list with "reply all ★, or name the ids you'd change".
3. The reviewer role (`.opencode/agent/reviewer.md` body): read and grep first. Run only what a claim needs: kondo on your paths, or one focused test namespace. Never the full suites, the UI suites, `^:timing` tests, seed sweeps, the scorecard, a benchmark or the app, because other agents share this machine. Write the plan file early and add to it as you go.
4. Header: `**Status:** Proposed (2026-12-15)`, `**Last verified against:** 113fbdec`, **Depends on**, **Supersedes** and **Related findings** as the guide defines them. Put `Related findings: beyond-gaps <your gap id>` plus any review finding you build on.
5. Write for this owner. Their words are in the plans' *Start here* sections and the README. Short sentences, concrete stage effects, no marketing.

## BEYOND evidence (read-only, other repo)

`/Users/zubair/Documents/github/proj-beyond-fb` holds the BEYOND 5.8 reverse engineering. Use it to say what BEYOND does. Never copy its code or binary data into a plan, and never present BEYOND's design as the requirement. The plan serves this app.
- `beyond58/docs/projector-calibration-files.md`: projector vs projection zone, colour shift, shutter delay, scan optimisation (`TlaOptimizeParam`), UGC terms, free-form mesh, Also-To windows, BAM.
- `beyond58/docs/fb4-scanner-samples.md`, `fb4-alternate-optimizer.md`, `fb4-scanner-timing.md`: how BEYOND's optimizer expands points (endpoint repeats, inter-section blanking).
- `beyond58/docs/cue-types.md`, `cue-image-bodies.md`: the cue kinds and image classes (Abstraction, Shape, Synth, Text with stroke fonts).
- `beyond58/docs/timeline-effects.md`, `laser-idn-conversion-fidelity.md`, `laser-idn-conversion-plan.md`, `laser-idn-import-probes.md`: BEYOND's effects and what the converter couldn't map to this app.
- `_temp/features/dfm_captions.py` prints the main window's menu captions: `./.venv/bin/python _temp/features/dfm_captions.py _temp/calib/dfm58/TMAINFORM.dfm`.
- Pangolin's feature table: https://pangolin.com/pages/compare.

## Work in flight on other branches (don't duplicate or contradict; cite, and add to Depends on where it applies)

`scripts/lanes` (run from the worktree) lists them. The ones near these gaps:
- **target-steps** (Ready, being built on `target-steps/p0-p1`, `p2`, `p3-p4`): zone patterns, the pattern pads and the step grid go. A cue's target becomes a list of groups it steps through. Plan: `/Users/zubair/Documents/github/laser-idn-worktrees/target-steps-plan/plans/2026-12-15-target-steps/00-plan.md`. Don't build on `:zone-pattern`.
- **grid-addressing** (In progress on `grid-addressing/p2` and `alpha/integration3`): cues get stable ids, and the grid becomes a layout over them. `plans/2026-12-13-grid-addressing/00-plan.md@6770f13d`. New saved references to a cue should use its id, not `[col row]`.
- **estop-and-blackout** (In progress, `../laser-idn-worktrees/estop-and-blackout-p1/plans/2026-12-15-estop-and-blackout/`): BLACKOUT is split into E-STOP and a plain BLACKOUT.
- **file-format-versions** (In progress): saved files carry a format stamp. `plans/2026-12-13-file-format-versions/00-plan.md@6770f13d`.
- **param-automation** (In progress, P5–P8 planned): its P8 is modulation envelopes on clips. `plans/2026-12-04-param-automation/00-overview.md`.
- **protocols** (In progress): DMX in and out, and MIDI/OSC feedback. `plans/2026-12-09-protocols/`.
- On master at `113fbdec`: the Bend effect landed and Lens Distortion was deleted (`6ef250a3`).

## Reply

Under 3,500 characters:
- the plan path and its tier;
- the phases, one line each;
- the owner questions, each with its ★;
- anything that changes the gap. For example, the gap is already reproducible after all (say how, with `file:line`), or an in-flight plan already covers part of it.
