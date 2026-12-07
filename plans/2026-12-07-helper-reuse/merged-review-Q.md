# Quality review (whole diff 83cb49c2..HEAD -- src test), helper-reuse/integration at cc871d7e

Reviewer Q: the `quality-review` skill across every area, plus the deslop Remove list. Read-only; nothing run but git and grep (every finding is *Read*). Views and css are lane D's, not merged yet, so their leftover copies are not findings here.

Checks that don't fit this diff: 5 (decide-and-act) and 6 (feature logic in shared paths). The diff is swaps onto shared helpers and adds no new branching or feature code to the clock, frame service or pipeline. Check 8 (dependency direction): no violation. `idn/` and `output/` now require `animation.cue-timing` and `animation.types`, and `backend/` and `services/` require `animation.fit-guard`, all pure, so that's allowed.

No blockers. Every finding is should-fix or nit.

## Findings, most severe first

### Q1. should-fix (check 2, copies that disagree): a show's length is read four ways, and subs' reader bypasses the new finite one
- `src/laser_show/timeline/shows.clj:157, :242, :329` each write `(cue-timing/finite (model/effective-length show))`. `:157` and `:242` also each write the "finite and > 0" test.
- `src/laser_show/subs.clj:3269` (`now-playing-show`) is in the same map as the `:tc-start` and `:anchor-ms` fixes lane C made (A4): `:length (max 0.0 (double (or (model/effective-length show) 0.0)))`. A saved `:timeline/length` of NaN shows NaN, Inf shows Inf, and text throws a ClassCastException in the subscription. `shows/length-beats` gives 0.0 for all three, so the copies disagree.
- Why it matters: the next fix to "a show's length" lands in one copy, as this one did.
- Fix: one public reader where the data lives, `model/finite-length` (finite or nil) or a public `shows/length-beats`. Use it at the three shows.clj sites and in subs:3269. Add NaN, Inf and text to `subs-test/now-playing-examples-test`.

### Q2. should-fix (check 2): `:timeline/tc-start` is read at about 8 sites with 4 different rules
- New rule (cc871d7e), `shows/tc-range` at `src/laser_show/timeline/shows.clj:158-160`: nil gives 0.0, a bad value gives no range.
- The Shows table row at `shows.clj:361`, `subs.clj:3274` and `rekordbox/apply.clj:34` use `(or (cue-timing/finite start) 0.0)`, so a bad value gives 0.0. The row then has `:tc-start-s 0.0` next to `:tc-end-s nil` from tc-range: one map, two answers.
- These bypass any finite read: `events/handlers/shows.clj:282` (`tc-start-text`, `(or … 0.0)` into `tc/seconds->tc`), `timeline/playback.clj:139`, `timeline/timecode.clj:100` and `timeline/model.clj:1365-1371` (`(double tc)`; text throws, NaN passes). playback and timecode are on the chase path, which `show-time/chase-each`'s per-cue catch covers, so it goes dark rather than crashing.
- Fix: one `shows/tc-start` reader (nil gives 0.0, otherwise finite or nil) used at all of these sites. Its nil-vs-0.0 rule is then a single decision.

### Q3. should-fix (check 2, copy of a fixed helper): step_grid's `move-row` splices by hand and keeps the SubVector defect 43e34153 fixed
- `src/laser_show/routing/step_grid.clj:183-184`: `(into (subvec rs 0 i) (subvec rs (inc i)))`, then `(into (conj (subvec others 0 j) ref) (subvec others j))`. This is a remove-at plus an insert-at.
- The result is a SubVector stored in `params :zones`, which goes into saved state. It is the defect lane C reported and phase 0 fixed in `u/insert-at` and `u/remove-at`. `step_grid.clj:131` `(subvec ss 0 n)` stores a view the same way.
- Lane A skipped these as a phase-0 file.
- Fix: `(u/insert-at (u/remove-at rs i) j ref)`. It's equivalent, because j is already in 0..(count others).

### Q4. should-fix (check 2, a copy left behind): `routing/zone_patterns.clj:357` keeps a private `and-list`
- Review 03 (:73) and review 04 both list it. No lane did it: it's lane A's file, and lane C did zone_groups and subs.
- It shadows `u/and-list` by name and differs on purpose for 0 items ("nothing").
- Fix: `(if (seq xs) (u/and-list xs) "nothing")`, or name it `place-list`.
- The safety stage's copy (`events/safety_guard.clj:38` `names-text`, and `:33` projector-name) is the owner's call. Named, not proposed.

### Q5. should-fix (checks 2 and 3, a reader and its defaults): the rate and offset defaults are literals at 5 sites
- C7 made `zone-remap/number-or` public as "one reader for a pattern's rate and offset". Each caller still passes its own default: `zone_patterns.clj:185` (1.0), `:212` and `:267` (0.25), `:268` (0.0), and `zone_remap.clj:330` (0.0 and 1.0).
- Those values copy the `:default`s in `pattern-parameters` and `cycle-parameters` (`zone_patterns.clj:87-88, 105-106`). Edit one table and the readers drift.
- The diff also inlined `(u/map-into :key :default pattern-parameters)` twice (`:135`, `:143`), where `defaults` used to be.
- Fix: readers named in zone_remap, which both namespaces require: `pattern-rate`, `cycle-rate` and `offset`, each with its default given once.

### Q6. should-fix (check 2, similar helpers in two lanes): "finite, clamped to lo..hi, else a default" is written 4 times
- Lane A: `animation/effects/points.clj:46-48` and `routing/zone_remap.clj:140-147` (`clamp-width`).
- Lane B: `timeline/quantize.clj:31-37` (`clamp-amount`) and `timeline/layout.clj:254-261` (`clamp-detail-height`, through layout's private max/min `clamp` at `:200`).
- Fix: one `cue-timing/finite-in ^double [x ^double lo ^double hi ^double default]` using Math/clamp, which keeps the hints.

### Q7. should-fix (check 4 and copies): "finite and positive" by hand, next to `cue-timing/tempo`, which is the same test
- `vibes/watchdog.clj:39-40` (new), `subs.clj` duration text (new, `(when-let [ms (cue-timing/finite ms)] (when (pos? …)))`), `shows.clj:160` and `:246`, `quantize.clj:27` `positive?`, and `rekordbox/xml.clj:49` and `onelibrary.clj:73` `positive` (lane C skipped those two).
- Fix: `cue-timing/positive` (finite and > 0, else nil), with `tempo` defined as it.

### Q8. should-fix (check 2): layout copies replay's finite-pair test instead of sharing it
- `timeline/layout.clj:424` (new): `(and (cue-timing/finite b) (cue-timing/finite v))` on a `[beat value]` point. That is `replay/finite-point?`'s body, which lane B made public in the same diff for recording.
- Layout can't cheaply require replay, which pulls in effects, pulses and faders.
- Fix: move `finite-point?` to `timeline/model` (the item shape's owner). Replay, recording and layout then all call it.

### Q9. should-fix (copies left in other areas): phase-0 timing and thread helpers not used at
- `common/worker.clj:36, :38` (`join-fully`, the phase-0 file itself; review 02 A7 listed `worker.clj:28`).
- `animation/show_time.clj:885` `(* STALE_MS 1000000)`.
- `input/djlink.clj:449` `(* device-wait-ms 1000000)`.
- `input/link.clj:332` `(quot now-ns 1000)`, which is `nanos->micros`.
- `input/gamepad.clj:208-211`, a hand-made daemon Thread, which is `worker/daemon-thread`.
- The `(/ ns 1e6)` fractional-ms sites (show_clock:334, show_time:899, decks:216, mtc:160) are not `nanos->ms` (that one truncates), so they're correct as they are. They are 4 copies of a missing `nanos->ms-double`: a plan item.

### Q10. nit (check 2): the "parameter defs to {key default}" reader is written 4 times
- `effects/default-params` (`effects.clj:81`), the new `modulator-registry/param-defaults` (`:64`, which also drops nil defaults), `presets/get-default-params` (`presets.clj:141`), and zone_patterns inline twice (Q5).
- The nil-dropping difference predates the diff and is harmless after `merge`.
- Fix: one helper, `u/` or a small `animation/params`. The modulator one composes it with `filter-vals some?`.

### Q11. nit (check 7, pass-throughs)
- `vibes/library.clj:296` `index-of`: the diff reduced it to `(u/index-where #(= x %) xs)`. Three callers, so this is an argument-order shim. Inline it, or use `.indexOf ^java.util.List` as rig.clj does.
- `events/helpers.clj:37` `h/finite-number?` is now `(some? (cue-timing/finite v))`, and the diff added a caller at `events/handlers/projector.clj:592`. It predates the diff; deleting it is a plan item.
- `vibes/library.clj:337`: the caller still clamps `(max 0 (min to (count others)))` before `u/insert-at`, which clamps itself. Drop it.

### Q12. nit (check 3): the same nil-map guard is written two ways
- `(fnil u/remove-vals {})` at input.clj:593, projector.clj:736, zone_maps.clj:332 and zone_patterns.clj:140.
- `(u/remove-vals (or was {}) …)` at `events/handlers/vibes.clj:107`.
- Make it one form. Five wrappers also suggest the nil-in/nil-out contract of `u/filter-*` and `u/remove-*` is the wrong default for these callers: a phase-0 question for the owner.

### Q13. nit (check 2): two hand-made bounded MRU caches
- `routing/targets.clj:232-252` `!track-cache` (`identical?`) and the new `animation/effects/calibration.clj:37-56` `!lut-cache` (`=`). The shape is the same: a vector of pairs, newest first, `take (dec n)`.
- Two sites with different key tests: a plan item if a third appears.

### Q14. nit (check 8): a test reaches a private atom
- `test/laser_show/animation/effects/calibration_test.clj` reads `@#'laser-show.animation.effects.calibration/!lut-cache` to check that the cache stays bounded.
- Better: a small public `lut-cache-count`, or check the bound through identical arrays only.

### Q15. nit (deslop 3, phase 0): `u/cell-label` (`common/util.clj:244`) defaults a nil col or row with `(or row 0)`
- All 5 callers destructure a real cell. Make the arguments required.

### Q16. nit (deslop 2): some docstrings restate the code
- The six `handle-*` "Thin wrapper that delegates to effect-params. Extracts params-path…" docstrings in `events/handlers/chain/params.clj:23-66` now describe a private `params-path` call. They predate the diff, but the diff rewrote those bodies.

### Q17. nit (deslop 5, dead code): `curves/clamp` and `osc/mapping-summary`
- `animation/effects/curves.clj:18` `curves/clamp` has only lane D's view caller left. Delete it after lane D, as lane A asked.
- `input/osc.clj` `mapping-summary` and `format-address-mapping` have no caller, per lane C's note. Deleting them is the owner's or integrator's call.

## Files over 1,000 lines the diff created or grew
None. The five already over 1,000 lines all shrank: events/core.clj 1446 to 1443, events/handlers/projector.clj 1033 to 1029, subs.clj 3325 to 3321, timeline/model.clj 1640 to 1632, timeline/recording.clj 2010 to 2006.

## Copies, grouped by what they copy

| What | Sites | Disagree? |
|---|---|---|
| show length, finite | shows.clj:157, :242, :329; subs.clj:3269 | yes (subs: NaN/Inf shown, text throws) (Q1) |
| :timeline/tc-start read | shows.clj:158, :361; subs.clj:3274; apply.clj:34; handlers/shows.clj:282; playback.clj:139; timecode.clj:100; model.clj:1365 | yes (Q2) |
| vector splice by hand | step_grid.clj:131, :183-184 | SubVector kept (Q3) |
| and-list | zone_patterns.clj:357; safety_guard.clj:38 (owner's call) | on purpose, for 0 items (Q4) |
| rate/offset defaults | zone_patterns.clj:185, 212, 267, 268; zone_remap.clj:330 vs the param tables | not yet (Q5) |
| finite, clamped, else default | points.clj:46; zone_remap.clj:140; quantize.clj:31; layout.clj:254 | no (Q6) |
| finite and positive | watchdog.clj:39; subs duration text; shows.clj:160, :246; quantize.clj:27; xml.clj:49; onelibrary.clj:73; = cue-timing/tempo | xml and onelibrary don't check finite (Q7) |
| finite [b v] point | layout.clj:424; replay.clj:143 | no (Q8) |
| ms/ns/µs and daemon thread by hand | worker.clj:36,38; show_time.clj:885; djlink.clj:449; link.clj:332; gamepad.clj:208 | no (Q9) |
| params to {key default} | effects.clj:81; modulator_registry.clj:64; presets.clj:141; zone_patterns.clj:135,143 | modulator drops nils (Q10) |
| nil-map guard on remove-vals | input.clj:593; projector.clj:736; zone_maps.clj:332; zone_patterns.clj:140; vibes.clj:107 | no (Q12) |
| bounded MRU cache | targets.clj:232; calibration.clj:37 | key test differs, on purpose (Q13) |

Left as designed (not findings): `timeline/takes.clj` and `vibes/refs.clj` keep their own index-of, because they require nothing. `vibes/rotation.clj:40`'s hand finite check gives its reason (no boxing per tick). The safety-stage copies (projector-name, names-text, remove-at in safety_guard; finite-number? in safety.clj and frame_rules) are the owner's call.

VERDICT: ship. No blocker; Q1–Q9 are should-fix follow-ups. Q1 and Q3 are the ones worth doing before landing: one is a sub that shows NaN or throws on a bad saved length, the other a SubVector written into saved state.
