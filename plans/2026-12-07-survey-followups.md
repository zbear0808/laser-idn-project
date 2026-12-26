# Survey follow-ups: what the 2026-12-07 survey fixes left

**Status:** In progress: items 1, 2, 5–8 done; 3, 4, 9, 10 and Q1 open   **Last verified against:** 5ad5a88d
**Depends on:** none   **Supersedes:** none   **Related findings:** the survey-fixes reviews (`test-results/survey-fixes-review/01–03`, local); the deleted plan `plans/2026-12-07-survey-fixes/` (read it with `git log --diff-filter=D --format=%h -1 -- plans/2026-12-07-survey-fixes/00-overview.md`, then `git show <hash>^:<path>`)

Each item is tier 0 or 1 on its own. None touches the safety stage.

## Start here

Items 1, 2, 5, 6, 7 and 8 are done, and Q2 (by repo-deslop). Next is Q1, then items 3 and 4 in any order.

## Items

1. **Splitting the large timeline files.** *Done: `9640b978` split `recording.clj` into session, capture and takes; `91e0ebd4` moved the take ops to `timeline/takes.clj`.*
2. **`recording.clj`'s `boundary`.** *Done: `6e7f9457` (`boundary-kind`, a classifier, and one apply step).*
3. **A third copy of the loop rule.** `cue_timing/update-cue-timing` (:197-199) repeats `model/loop-brace`'s rule; the two agree. Move `loop-brace` down into `cue-timing`, as `default-bpm` was moved, and have `model` and the clock both call it.
4. **`animation/chain_paths.clj`** holds paths into app state and UI state (`[:ui :dialogs …]`), and `extractors/resolve-items-path` is an older copy of the same table. Make it one table, under `state/`.
5. **`subs.clj`'s literal MIDI and OSC paths.** *Done: `400699ee` (`input.status/midi-path`, `osc-path`).*
6. **`events.helpers` in the handler ban.** *Done: `776bd82d` (kondo's `event-helpers` ban in handler-free code).*
7. **`input/learn.clj` requires `handlers.input-mapper`.** *Done: `74627fd6` (the mapper moved to `input/mapper.clj`).*

8. **The output-lifecycle flake.** *Done 2026-12-14 on `tech-debt/lifecycle` (`plans/2026-12-13-tech-debt-review/as-built-lifecycle.md`).* The cause was neither `forget!` nor `clear!`: the run 47991475791 log shows the open's error kept until the engine recovered after 2 failures. `thread-state` read the thread twice (`.isAlive` false while NEW, then `.getState` RUNNABLE once `.start` ran), so a status read just after `start!` said "The streaming thread ended". `b38b62b9` (2026-12-08) made it one `.getState` read, the day after the tag went on, and every failing run predates it. Reproduced with the two-read code and `Thread.start` delayed 5 ms (7 of 10 red); HEAD passes 30 of 30 with the same delay. The question this item asked, whether a replaced engine's ended thread should show: no. The walk's new inv 9 (the status sampled every ms) found every Stop and restart flashing "The streaming thread ended" between `stop-all!`'s join and close, so `projector-status` now says it only for a running engine. The `^:timing` tag is off `failing-open-is-reported-and-retried-test`. The integrator runs `OUTPUT_WALK_SEEDS=200`.

9. **Edge points on a flat curve.** `timeline/envelope_ranges.clj`'s `laid` and `cleared` always write a point at each edge, so a clip nudged eight times over a one-point curve leaves 10 equal points. The values are right. Skip an edge point that lies on the line.
10. **The parameter readout rebuilds every envelope.** `automation/param-value-at` calls `track-envelopes` for the whole show on each redraw (21 KB a call with 20 automated tracks). Build it once in `subs/timeline.clj`'s `param-automation-readout`. UI only.

## Questions for the owner

- **Q1. MIDI listeners and a missing `:enabled?`.** `input.midi`'s two listeners treat a missing `[:backend :input :midi :enabled?]` as off. The new shared check (`input.status/midi-enabled?`) treats it as on. App state always has the key, so the two never disagree on stage.
  - ★ Make the listeners use the shared check, so there is one rule. It's a one-line change with a test.
  - Or leave them as they are.

  Blocks nothing.
- **Q2. kondo's `:unused-binding`.** *Done by `plans/2026-12-07-repo-deslop/` (D1, all ★ on 2026-12-07): on at warning, every site fixed, `idn.hello` exempt until tech-debt/07.* Was: With destructured function arguments and `:as` names exempt, it reports about 54 sites. Most are unused callback arguments and theme-colour names, plus a few dead locals, one of which hides an outer `refs`.
  - ★ Turn it on at warning and fix every site in one commit. CI fails on warnings, so the fix has to land with it.
  - Or keep it off and write the reason next to it in `.clj-kondo/config.edn`.

  Q2 blocks nothing, but do it when few branches are open, since it touches many files.

Reply all ★, or name the ids you'd change.
