# As built: the fix round (lane `fixes`)

Branch `helper-reuse/fixes`, worktree `../laser-idn-worktrees/helper-reuse-fixes`, from `helper-reuse/integration` at 1387da5c. It builds `merged-review-Q.md` Q1–Q9, the nits Q11 (index-of, the extra clamp), Q12, Q14 and Q16, review C's N1, and the coordinator's added item (the LUT cache's `defonce`).

## Commits

| Commit | What |
|---|---|
| 77b6cce0 | fix(timeline): `shows/tc-start` and a public `shows/length-beats` (Q1, Q2) |
| c772d228 | fix(animation): the RGB Curves LUT cache is a `def`; its test checks reuse and the bound through `channel-luts` (coordinator's item, Q14) |
| 0c6ca9ca | refactor(routing): step_grid `move-row` uses `u/remove-at` and `u/insert-at` (Q3) |
| 9122769f | refactor(routing): `zone-remap/pattern-rate`, `cycle-rate`, `offset`; zone_patterns uses `u/and-list` (Q4, Q5) |
| 807673f5 | refactor: `cue-timing/finite-in` and `cue-timing/positive` (Q6, Q7) |
| 07dbd0a1 | refactor(timeline): `finite-point?` moved to `timeline.model` (Q8) |
| 3156dc45 | test(animation): the malformed-follower test follows Q1/Q2 |
| 35ee250f | refactor: the phase-0 timing and thread helpers (Q9) |
| 01163534 | fix(rekordbox): a whole number past the long range reads as missing (C N1) |
| 88577450 | refactor(vibes): library `index-of` and move-vibe's extra clamp gone (Q11) |
| 774fa487 | refactor(events): `fnil` nil-map guard in the vibes handler (Q12) |
| a09f123d | docs(events): chain/params handler docstrings (Q16) |
| a8b19c31 | refactor: deslop |

## Bad-value fixes: red, then green

- **Q1/Q2** (77b6cce0). Red log `test-results/logs/20261207-115830-926.log`: shows-test didn't load (`shows/tc-start` didn't exist). Playback's chase and seek-beat, timecode's `show-seconds`, model's nudge-alignment and the handlers' edit-lifecycle all failed or threw on NaN, Inf or text. Green afterwards: 252 tests in those namespaces plus subs.
  - `shows/tc-start`: 0.0 when the start is missing or nil, nil when it isn't finite.
  - `tc-range` is nil when the start is nil. The Shows row's `:tc-start-s` is now nil (it was 0.0). The now-playing `:tc-start` is nil too.
  - The table's TC edit starts empty.
  - `playback/chase-beat` gives nil, so that show never chases.
  - `shows/length-beats` is public. The now-playing `:length`, `tc-range`, `djlink-problem`, and playback's `inside?` and `seek-beat` all read it.
- **The show_time test** (3156dc45). After Q2, 11 assertions in `a-malformed-follower-stops-only-itself-test` went red, because a timecode start or length given as text no longer throws in the MTC chase. Those blocks now expect dark, nothing in `:failed` and no report. The per-cue catch's report and recovery are still tested, through a CDJ show whose anchor is text, which still throws. `chase-each`'s docstring is updated.
- **Q8** (07dbd0a1). `layout/automation-points` threw on a point that isn't a pair. The red run: "nth not supported on this type: Double". It now skips that point.
- **C N1** (01163534). The red run on `Size="1e300"`: "Value out of range for long: 1.0E300". `->long` now checks the range exactly where `RT.longCast` throws.

The refactors argue their equivalence in each commit body.

## Tests run (focused)

The last run covered 36 namespaces, 776 tests and 55,149 assertions, with 0 failures (log `20261207-121349-612`). It included:
- open-sweep
- shows, subs, every rekordbox namespace
- zone-patterns, zone-remap, step-grid
- playback, timecode, model, layout, replay, recording, quantize
- shows-handlers, show-time, cue-timing
- points, calibration, effects
- watchdog, vibes library, the vibes handler, chain-params
- worker, timing, djlink, link, gamepad

kondo on `src test`: 0 errors, 0 warnings. `clj -M:mac-arm:reflection` passed, and the baseline is unchanged.

## Contact sheets

The script is `test-results/hr-fixes/sheets.clj` (gitignored). It draws:
- starter [0 0] and item-zones [0 0], each with:
  - a Decimate effect;
  - a cue Chase pattern, width 2, with `:rate "x"` so the default rate is read;
  - RGB Curves on Laser 1;
  - the render, calibrated and sent rows;
- selectors [0 0] and [1 0], item-zones [0 0] and timeline [0 0].

The before sheets (1387da5c) are `test-results/hr-fixes/*-before.png`; the after sheets (a09f123d) have the same names ending `-after.png`. All 6 pairs are byte-identical (`cmp`), so the frames didn't change.

## Deviations, and what I left alone

- **Q2, readers below `timeline.shows`.** `timecode/show-seconds` and `model/nudge-alignment` can't require shows, because shows requires them. They read the start through `cue-timing/finite` instead: the readout counts from 0, and a nudge leaves a bad start as it is. `rekordbox/apply/anchor-ms` is unchanged. A missing start has to fall through to the first downbeat there, and `tc-start`'s 0.0 doesn't fit that rule. It already skips a missing or bad start.
- **Q2's consequence.** A follower whose timecode start or length is text used to throw, go dark and show a `:show-clock/run-failed` notice. Now it stays dark silently, as for a show with no range.
- **Q3.** The "SubVector in saved state" problem doesn't happen. `normalize` rebuilds `:zones` and `:steps` after every edit, and I checked that both are `PersistentVector`. So Q3 is a refactor only, and set-length's `subvec` is left as it is.
- **Q5.** The single place for the defaults is `zone-remap/pattern-defaults` and `cycle-default-rate`, not the tables, because zone_remap can't require zone_patterns. The tables' `:rate` and `:offset` `:default`s read those values. The other keys of the table still repeat `pattern-defaults`; that's a follow-up.
- **Q7.** `onelibrary`'s `positive` is left. It works on longs and returns them as they are, and `master-id` is built from one, so a double would change its text.
- **Q9.** timing.clj multiplies unchecked, so a value past 292 years in ms would wrap instead of throwing.
- **Left on purpose:**
  - the brief's items: `takes.clj`, `vibes/refs.clj`, `rotation.clj`, `u/cell-label`, `curves/clamp`, `osc/mapping-summary` (Q15, Q17);
  - Q10 and Q13, which are plan items;
  - `h/finite-number?` from Q11, a plan item;
  - `zone_maps.clj:158`'s `(double …)`, which stops `Math/clamp` reflecting;
  - the safety-stage copies.

## Requests for other lanes (lane D, views)

1. `views/components/show_table.clj:171`: `:tc-start-s` can be nil now, meaning no timecode start. Show it as `:tc-end` does:
   `:tc-start (if-let [s (:tc-start-s row)] [(tc/format-tc (tc/seconds->tc s (or (:fps row) 30))) "shows-cell-mono"] ["—" "shows-cell-muted"])`
2. `views/components/visual_editors/timeline_editor.clj:1050`: `:tc-start (:timeline/tc-start cue 0.0)` → `:tc-start (shows/tc-start cue)`. The ruler's `layout/time-ticks` treats nil as 0. The raw read lets text through to `(double …)`.
3. `views/components/visual_editors/timeline/inspector.clj:359`: `tc-start (:timeline/tc-start cue 0.0)` → `tc-start (or (shows/tc-start cue) 0.0)`, or show the field empty when it is nil. Today, text there throws in `tc/seconds->tc`.
4. `now_playing.clj:55` already handles a nil `:tc-start` with `(or tc-start 0.0)`; no change is needed.
