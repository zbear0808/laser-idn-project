# Target steps: survey brief (batch 1)

Read-only survey for the plan `plans/2026-12-15-target-steps/00-plan.md`. Worktree `/Users/zubair/Documents/github/laser-idn-worktrees/target-steps-plan`, branch `target-steps/plan`, base origin/master `6f7df0f4`. Don't edit any file but your report. Cite `file:line` at `6f7df0f4`.

## The owner's ruling (2026-12-15)
- Zone patterns go. A zone pattern is the `:zone-pattern` effect (`animation/effects/zone.clj:19`, `routing/zone_patterns.clj`, `routing/zone_remap.clj` `run-pattern`), on a cue's `:zone-patterns` or in an effects-grid cell, with its styles (Alternate, Chase, Ping-pong, Random, Shift, Swap, Steps), its params (Moves/`:source`, `:from`, Path, Width, Seed, Follows the pattern pads, modulators and keyframes on them), the pattern pads (As set, Off, a pad per style; `[:pattern-pads]` state, the Grid tab's strip, Perform's ZONE PATTERN row, the `:pattern-pad` trigger action) and the Pattern chip / zone pattern window.
- In their place (option B): **a cue's target can be a list of groups it steps through at a rate.** Working name: *target steps*. It covers what Chase, Alternate and Steps do. It needs a **visual editor like today's step grid window** (`views/dialogs/step_grid_editor.clj`, `views/components/step_grid.clj`, `routing/step_grid.clj`, `events/handlers/step_grid.clj`): rows are groups, columns are steps, a step lights some rows.
- Working design (the plan settles it; report what helps or blocks it):
  - It lives on the cue, not as an effect. Each tick the cue's own target is the groups lit at its current step; items that inherit the cue's target follow, items, tracks and groups with their own target stay. A step with nothing lit is a rest: the cue's inheriting items are dark on it.
  - The per-tick hook is the cue fallback: `targets/cue-fallback` is called per tick in `services/frame_service.clj:384`.
  - It keeps a rate, an offset, what it steps on (the beat or a pulse: `zone-remap/step-on`, `pattern-t`), count from (cue start or show beats), restart on. The rule styles survive only as "Fill with…" presets in the editor (`step-grid/from-style`).
- No migration: AGENTS.md § No Users Yet. Old shows with `:zone-patterns` needn't open.
- Open (report facts, don't decide): Reroute (`:reroute`, same stage) stays or goes; patterns in effects-grid cells (moving every playing cue at once) get a replacement or not; the Zone step key (`:zone-step`) and the STEP pad stay or go; Shift/Swap (permutations, not lit sets) are dropped.

## What each report holds
For your area:
1. **Delete**: whole namespaces, fns, defs, state keys, events, effects, subs, views, CSS, tests, with `file:line` and one line each.
2. **Change**: code that lives on but loses a pattern branch, or must learn target steps (before → after, as data where you can).
3. **Reuse for target steps**: what the new feature plugs into (the cue's target and its chip, the step grid's model, window, handlers and tests, pulses and step timing, refs rename/delete, audience checks, show lock, undo labels, clipboard, the preview's "Step 5 of 8"), with `file:line`.
4. **Risks**: tests or goldens that pin pattern behaviour (name the test vars), anything that touches the safety stage or audience gating (AGENTS.md § Safety Stage: say so, don't propose a change there), saved keys in `state/persistent.clj`, trigger-map actions `{:type …}`, the 60 Hz path (`services/show_clock.clj`, `services/frame_service.clj`).
5. Rough lines deleted per file.

Cite only what you've read. Plain markdown, under 250 lines, at the path your brief names. Reply with a summary under 3,500 characters.
