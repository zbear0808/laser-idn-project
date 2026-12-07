# Survey follow-ups: what the 2026-12-07 survey fixes left

**Status:** Proposed (2026-12-07)   **Last verified against:** 19d607ef
**Depends on:** none   **Supersedes:** none   **Related findings:** the survey-fixes reviews (`test-results/survey-fixes-review/01–03`, local); the deleted plan `plans/2026-12-07-survey-fixes/` (read it with `git log --diff-filter=D --format=%h -1 -- plans/2026-12-07-survey-fixes/00-overview.md`, then `git show <hash>^:<path>`)

Each item is tier 0 or 1 on its own. None touches the safety stage.

## Start here

Answer Q1 and Q2, then take the items in any order. Q2 and item 1 wait until few branches are open (`scripts/lanes`). The section-header gate is `tech-debt/13`'s phase 1, not here. Next is Q1.

## Items

1. **Splitting the large timeline files** (plan item). `timeline/model.clj` is about 1,650 lines, and its take editing (about 315 lines) lives there only because `takes.clj` would otherwise make a require cycle. `timeline/recording.clj` is about 2,000 lines and holds four separate parts. Name the seams first, using the `architecture-review` skill's deletion test.
2. **`recording.clj`'s `boundary`** decides and acts in one 13-branch `cond`, with the jump step written twice. Split it into a classifier that returns data and one apply step, and make the classifier's input → output table its test.
3. **A third copy of the loop rule.** `cue_timing/update-cue-timing` (:197-199) repeats `model/loop-brace`'s rule; the two agree. Move `loop-brace` down into `cue-timing`, as `default-bpm` was moved, and have `model` and the clock both call it.
4. **`animation/chain_paths.clj`** holds paths into app state and UI state (`[:ui :dialogs …]`), and `extractors/resolve-items-path` is an older copy of the same table. Make it one table, under `state/`.
5. **`subs.clj`'s literal MIDI and OSC paths** (around :2120-2186) should become `input.status/midi-path` and `osc-path`.
6. **`events.helpers` in the handler ban.** Pure dirs and one view still use `current-time-ms`, `ensure-item-fields` and `parse-number-text`. When `tech-debt/02` lands, move those three and add `helpers` to the kondo `handler-free` group.
7. **`input/learn.clj` requires `handlers.input-mapper`.** `input/` is outside the ban, but it's the same shape: move what it uses.

## Questions for the owner

- **Q1. MIDI listeners and a missing `:enabled?`.** `input.midi`'s two listeners treat a missing `[:backend :input :midi :enabled?]` as off. The new shared check (`input.status/midi-enabled?`) treats it as on. App state always has the key, so the two never disagree on stage.
  - ★ Make the listeners use the shared check, so there is one rule. It's a one-line change with a test.
  - Or leave them as they are.

  Blocks nothing.
- **Q2. kondo's `:unused-binding`.** With destructured function arguments and `:as` names exempt, it reports about 54 sites. Most are unused callback arguments and theme-colour names, plus a few dead locals, one of which hides an outer `refs`.
  - ★ Turn it on at warning and fix every site in one commit. CI fails on warnings, so the fix has to land with it.
  - Or keep it off and write the reason next to it in `.clj-kondo/config.edn`.

  Q2 blocks nothing, but do it when few branches are open, since it touches many files.

Reply all ★, or name the ids you'd change.
