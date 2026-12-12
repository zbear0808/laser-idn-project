# Audit 01: engine and saved shape (PA §1, §2, §3, §4 A1, §5 runtime, §7.1-7.3, §7.6, §8 A1)

Auditor: reviewer lane, read-only, against `c41d81cb` (worktree HEAD `ed602d32`, brief only on top). *Read* = read the code; *Ran* = a one-shot probe (`clj -M:mac-arm /tmp/pa-probe-01.clj`, loads every effect namespace and lists the parameters; no app, no suite).

## Summary

The engine approach survives: a curve is an `:automation` item with `:param`, indexed with the replay index, evaluated once a tick in `cue-render` and carried on the show's timing context into every clip, track and folder chain. Every line reference in §1-§5 for my files has moved (the files shrank: `frame_service.clj` 624 lines, `effects.clj` 599, `replay.clj` 484, `model.clj` 1,405), but each named fn still exists and does what the plan says, with one exception and four wrong facts that change the plan:

1. **Blocker (Read):** `resolve-effect-params` is the **zone stage's** resolver (its only callers are `run-zone-stage`, `frame_service.clj:317`, and the Map cycle, `show_clock.clj:234`). The cue's zone patterns run on the **show's** timing context (`stage-patterns`, `frame_service.clj:303-311`), so the plan's hook in `resolve-effect-params` would make zone patterns automatable. §9 and invariant 4 say the opposite, and it would let light go somewhere new without the owner's yes. Hook `make-effect-transducer` only, skip zone-stage defs there too, and test that `resolve-effect-params` ignores the key.
2. **Wrong numbers (Read):** `:x-scale` declares **-5..5**, not 0..4 (`effects/shape.clj:29-34`), so every value in §7.1, §7.2 and §7.4 is wrong. The flat start for 1.0 is 0.6, and 0.5 means a scale of 0 (the frame collapses to a dot). There's no `:segments` `:int` parameter. The only `:int` parameters are `:decimate`'s `:kpps` (1..100) and `:fps` (5..120) (Ran).
3. **Moved fn:** `finite-point?` is `model/finite-point?` (`timeline/model.clj:607-614`), not `replay.clj:140-146`.
4. **R-1 pins exist, but they aren't byte for byte:** `replay-golden-test` (`replay_test.clj:476`) pins index-level values (pulses, look, dark, faders, rounded to 1e-6) on `replay-show.edn`, not frames and not `recorded-show.edn`. The rig-shows golden (`rig-shows-route-as-recorded-test`, `rig_shows_test.clj:92`) pins frames hashed in steps of 1/65536, and only for shows with no replay index. `recorded-show-round-trips-test` is at `persistent_test.clj:320`, not `:391`. The one true byte-for-byte pin is the plan's own `identical?` test (A1.3).
5. **Invariant 6 can't hold as written (Read):** split (`split-clip`, `model.clj:826-837`), cut-out (`:847-858`), comp's copies (`lane-copy` and `main-copy`, `:884-892`) and the overdub's `refresh-ids` (`recording.clj:1160`) each copy one item with fresh effect ids (or keep duplicated ones). So a split's right half silently loses its curve, and a multi-track take shares one effect id between several clips.

My recommendations: Q2, the curve wins (engine), with the UI saying the modulator is overridden. Q4, 0..1 of the declared range. Apply the value through the timing context inside `in-declared-ranges`' one pass. Linear in A1, with the third element fixed now as an `animation.interpolation` keyword, so A3 reuses the Ease curves for free.

## Staleness

| Plan claim | At `c41d81cb` | Verdict |
|---|---|---|
| §1.1 `effects.clj:416-421` (a modulator resolved per frame or per point) | `make-param-resolver` `effects.clj:487-537` (each effect's transducer calls it) | moved |
| §1.1 `keyframes.clj:1-19` (shape) | `keyframes.clj:1-20`; same shape. `:interpolation` per keyframe now includes `:ease-in-out` (`:12`) | true |
| §1.1 `calculate-time-position` `:43-67` | `keyframes.clj:78-93`; gains `:restart-on` (`pulses/rebase`) | moved |
| §1.1 `make-effect-transducer` `:373-433`, `user-params` `:410-413`, merge `:414` | `effects.clj:277-325`, `user-params` `:303-307`, `merge-with-defaults`+`in-declared-ranges` `:308` | moved |
| §1.1 / §3 `in-declared-ranges` `:169-186` | `effects.clj:135-145` (private); clamps modulators (`mod/bounded`) and, from keyframes only, numbers (`mod/within`) | moved |
| §4 `resolve-effect-params` `:734`, `:748-751` | `effects.clj:571-597`, `user-params`/`in-declared-ranges` `:587-591`; docstring: "For a zone-stage effect, which no transducer reads" (same at `6cc63379`) | moved; **its role makes the plan's hook wrong** (Risk R1) |
| §1.2 `fader-slots` `replay.clj:134-136` | `replay.clj:113-115` | moved |
| §1.2 / §4 `automation-index` `:148-165` | `replay.clj:135-147` (private, takes `playing` only) | moved |
| §1.2 / §4 `index` `:167-202` | `replay.clj:149-184`; nil unless presses, looks, blackouts, bed or automation | moved |
| §1.2 `curve-at` `:357-371` | `replay.clj:327-339` (private, primitive, binary search via `upper`) | moved |
| §1.2 `automation-at` `:373-390` | `replay.clj:341-358`; tie rule as stated (later start, then show order) | moved |
| §1.2 `automation-items` `:450-473` | `replay.clj:412-429` | moved |
| §7.1 `finite-point?` `replay.clj:140-146` | `model/finite-point?` `model.clj:607-614`; reads `[b v]` only, so a third element is ignored, as the plan wants | **moved namespace** |
| §7.2 "index clamps to 0..1, `replay.clj:161`" | `clamp01` in `:vs`, `replay.clj:146` | moved |
| §1.2 own beat `model.clj:283`, `:489-506` | `trim-start` `model.clj:221-236` (an automation item's lo at `:232`); a negative `:timeline/offset` on automation is dropped by `normalize-take-keys` `:419-437` (`:433-435`) | moved |
| §1.2 / §3 `index-replays` `show_time.clj:536-587`, `:replay` `:562` | `show_time.clj:410-456`; runtime `:replay` documented at `:79`, `:91`; only for show keys (`show-owners` `:402-408`) | moved |
| §1.2 / §4 `cue-render` `:462-521` | `frame_service.clj:347-404` | moved |
| `show-input-values` `:437-449`, `dimmer` `:451-460` | `:331-339`, `:341-345` | moved |
| BLACKOUT returns first `:494` | `:384-385` | moved |
| fader curves "once a tick" `:500-502` | `:386-387` | moved |
| `render-track-tree` `:380-397` | `:288-301`; passes the show ctx to track and folder effects | moved, true |
| grid's context `:645-646` | `grid-ctx (assoc global-ctx …)` `:519-520` (from `render-ctx`'s `:global-ctx`, never the cue ctx) | moved, true |
| `stage-patterns` `:399-412` | `:303-311`; **the cue's own zone patterns get the show's `timing-ctx`** | moved; see R1 |
| `wrap-into-loop` `:227-235` | `:182-188` | moved |
| `clip-timing-ctx` `playback.clj:46-74` | `playback.clj:52-74`; `assoc` onto the show ctx, so a new key survives | moved, true |
| Not in the plan: `apply-show-look` `frame_service.clj:406-421` | runs FX items' effects (ids copied from grid cells) on `look-ctx` = the show ctx + offset (`replay.clj:306-319`) | new fact; see R5 |
| §1.3 probe "32 `:float`, 2 `:int`, none without a range; 19 point effects" | Ran: 21 effects, 19 point, 2 zone-stage; 32 `:float`, 2 `:int` (`:decimate` `:kpps` 1..100, `:fps` 5..120), 3 `:choice`, 6 bool, 3 `:curve-points`; no number without a range | true; the probe now loads zone too |
| §7.1 / §7.2 / §7.4 "x-scale declares 0..4" | `:scale` and `:smart-size` `:x-scale` -5..5 (`shape.clj:29-34`, `:109-114`); `:hue` 0..360 (`color.clj:133-138`) | **wrong** |
| §7.2 `:int :segments 0..10` | no such parameter | **wrong**; use `:kpps` 1..100: 0.47 → 1 + 0.47·99 = 47.53 → 48 |
| §8 A1.1 `persistent_test.clj:391` | `recorded-show-round-trips-test` at `:320`; `recorded-show-holds-the-replay-shapes-test` `:360` uses `some` over `:automation` items, so a `:param` item won't break it | moved |
| §8 A1.1 `replay-golden-test` | exists, `replay_test.clj:476`; golden `test-resources/recorded-shows/replay-golden.edn` from `replay-show.edn` (not the file A1.1 edits); rows are `{:beat :pulses :look :dark? :faders}` | exists, narrower than "byte for byte" |
| §8 A1.1 "the rig-shows golden (`laser-show.routing.rig-shows-test`)" | `rig-shows-route-as-recorded-test` `:92`, golden `test/laser_show/routing/rig_shows/golden.edn`, frame numbers hashed in steps of 1/65536; its shows have clip and track effects (`timeline.edn`) but no recorded items, so `cue-render` never reaches its replay branch | exists; pins the no-index path only |
| §8 A1.6 scorecard | `test/laser_show/perf/scorecard.edn` has `:chain-1fx`, `:chain-4fx`, `:tick-show-plain`, `:tick-replay…`; ±15 % bands | exists; no row for a show with param curves |
| New since `6cc63379` to reuse | `interp/apply-interpolation` (`interpolation.clj:31-36`: `:linear :exp-decay :exp-grow :ease-in-out :step`, `IFn$DD`); the Ease modulators (`modulators.clj:168-197`, `ease-evaluator` `modulator_evaluators.clj:82-86`); `get-default-params` cached at registration (`effects.clj:124-128`, `register-effect!` `:112`) | reuse (D5, D6) |

## Risks

**R1. Blocker (Read): the hook in `resolve-effect-params` automates zone patterns.** §4 and §8 A1.3 put `automated-params` in `resolve-effect-params` too. That fn is only called for zone-stage effects (`run-zone-stage`, `frame_service.clj:317`, and the Map cycle, `show_clock.clj:234`), and the cue's own `:zone-patterns` run with the show's `timing-ctx` (`stage-patterns`, `:306-307`), which would carry `:param-automation`. A curve naming a zone pattern's id (a hand edit, or a later UI slip) would move light between zones, which needs the owner's yes (AGENTS.md § Safety Stage, "anything that lets light reach somewhere new"). Fix: no hook in `resolve-effect-params`; in `make-effect-transducer`, skip a def that `zone-stage-effect?` names (zone defs have an identity `:apply-transducer`, `zone.clj:35`, `:46`, and can sit in a clip chain). Add a test, `resolve-effect-params-ignores-param-automation-test`, and change A1.3 to test through `make-effect-transducer` only (and `apply-effect-chain`).

**R2. Should-fix (Read): §7's numbers use a range that doesn't exist.** See Staleness. With -5..5, a "flat at the current value" curve for the default 1.0 is 0.6, and a curve drawn through the middle passes through scale 0 (a collapsed frame, a dot). A user can set that by hand, so it's no new safety reach, but the canvas should label native values (D2). Re-derive §7.1, §7.2 and §7.4 from the real ranges, or pick a 0-based parameter for the examples (`:hue` 0..360, or `:intensity`'s amount).

**R3. Should-fix (Read): a param-only show now gets a replay index, which changes what "nothing recorded" means.** `index` returns nil only when nothing replays (R-6, `replay.clj:149-157`). Counting `:params` makes `active-runs` attach `:replay` (`show_time.clj:624-626`), and `cue-render` takes the replay branch for every hand-automated show: `pulses-at` on empty presses gives `{}`, `join-views` returns the live view itself (`pulses.clj:149`), and `dark?`/`look?` are false. The output is the same and the allocation is small, but the docstrings of `index`, `active-runs` and `cue-render` (R-6) all change, and every consumer of `(:replay entry)` (bed muting `:640-643`, `fader-overrides` `:458-490`) must keep working with an empty `:slots`. Alternative: a separate `:param-index` beside `:index` in the `:replay` entry, so `index`'s nil contract stays and `cue-render` checks it on its own. I recommend that: it's 10 more lines and keeps R-6's meaning.

**R4. Should-fix (Read): invariant 6 ("copies keep their links") breaks under split, cut-out, comp and overdub.** `split-clip` deep-copies the right half (`model.clj:837`), `cut-out` likewise (`:858`), and comp's `lane-copy`/`main-copy` (`:884-892`) copy one item at a time. Each gives the clip's effects fresh ids while its curve keeps naming the old one, so the right half of a split clip loses its automation with no warning. The overdub's `refresh-ids` (`recording.clj:1160-1172`) does the reverse: it renews only the item's `:id`, so several clips can share one effect id, and one curve drives them all. §4 lists move, quantize, duplicate and delete only. Either A2 splits a partner curve with its clip (reusing `split-clip` on the curve, then renaming `:param :effect` to the right half's new id) or the plan states the unlink. Either way, the rule for "one effect id held by several effects in the show" needs stating: today the transducer would drive every effect with that id (I recommend "all of them", documented in C-2).

**R5. Nit (Read): show-look chains get the curve too.** `apply-show-look` runs FX items' effects on `replay/look-ctx` of the show ctx (`frame_service.clj:409`), so a curve naming a grid cell's effect id would drive the show's recorded copy of that cell (FX items of one cell share ids). The plan offers FX items no Automate button, so only a hand edit gets there, and it stays inside the show (invariant 3 holds). Either `dissoc` the key in `look-ctx` or say "FX copies follow too". I'd `dissoc` it: one line.

**R6. Should-fix (Read): span-bounded curves snap back when a clip or the show grows.** A curve plays only inside `[start, end)` (`automation-at`'s rule). Automate makes a clip curve as long as the clip, and a track curve from 0 to the show's end *at that moment* (§7.4). Trim a clip's right edge out, or add content after the show's old end, and past the curve the parameter jumps back to its static value. For faders that's a hand-back to a live control; for a parameter there's nothing live to hand back to (Q3). See missing decision M3.

**R7. Nit (Read): the cost estimate.** Without curves, the added work is one `get` of `:param-automation` on the timing ctx per effect instance per chain per frame (on the grid's chains too), no allocation, so `:chain-1fx`, `:tick-show-plain` and `:tick-replay` shouldn't move. With curves, the plan's `automated-params` needs each key's spec: `(:parameters effect-def)` is a vector, so a lookup per key per frame is a linear seek. Cache `{key spec}` at `register-effect!` next to `::defaults` (`effects.clj:112`), or fold the curve into `in-declared-ranges`' existing pass over `:parameters` (D4). Then add a scorecard row (`:tick-show-param-curves`, one show, three curves) in A1, so the cost isn't left *unverified*.

**R8. Nit (Read): the R-1 wording.** Say what pins it: `no-param-automation-is-identical-test` (transducer level, truly byte for byte), `replay-golden-test` (index level, 1e-6), and the rig-shows golden (frames at 1/65536, no-index shows only). A1.1's new `a2`/`a3` go into `recorded-show.edn`, which neither golden reads. If the pin should cover a recorded show's frames, add a contact-sheet row of `recorded-show.edn` before code changes (A1.5 already asks for one; record the "before" in A1.1's commit).

**R9. Nit (Read): `:int` rounding and point count.** The only `:int` parameters are `:decimate` `:kpps` and `:fps`. Automating them changes the frame's point count over time, which the fit guard and the safety stage already bound downstream, so there's no new reach. Name the rounding (`Math/round`, half up) and give back a `long`, as the slider stores it.

**R10. Nit (Read): live edits and the index.** `index-replays` rebuilds when the cue isn't `identical?` (`show_time.clj:425`). A B4 live edit (`events/live_edits.clj`, `:chain/update-param` among `live-event-types`) gives a new cue every tick during a device-chain slider drag, so a show's whole index (now with param arrays) is rebuilt at 60 Hz for the drag. That happens today for recorded shows. Don't make A2's point drags live events without keying the param index on the `:automation` items' identity.

## Decisions

### D1: Q2, a curve and a modulator on one parameter
- **Options:**
  - A. The curve wins while it covers the beat, and the modulator runs outside it (plan).
  - B. Offset mode (Ableton Modulation): the curve moves the modulator's centre: `assoc` the config's `:min`/`:max` shifted by the curve's value, then `mod/bounded` as now.
  - C. Multiply: the curve scales the modulator's output, or its depth.
  - D. One source per parameter: Automate is off while ∿ is on, and the reverse. The engine still needs A for hand-edited files.
- **Pros:**
  - A: about 15 lines; the same rule as fader curves; a per-point modulator replaced by a number becomes a `ConstantNumber`, so it's cheaper.
  - B: keeps a modulator's motion under a drawn envelope (the Ableton look); per-point modulators keep their shape.
  - C: a simple "fade the wobble in" shape.
  - D: no hidden overridden state; the clearest UX.
- **Cons:**
  - A: a clip curve spans its whole clip, so in practice the modulator never runs again while ∿ still shows it as on. It also jumps at the span's edges.
  - B: a new semantic per modulator type (what is "centre" for Step, Input, Envelope?); one config `assoc` per frame per automated key, and per-point modulators recompile per frame anyway (`compile-per-point-modulator` has no cache), so the cost is small. But it needs `:mode` in C-2.
  - C: no meaning for 0..1-of-range values; it fights `mod/bounded`.
  - D: blocks a real use (a sine outside the curve's span); it's UI work in A2.
- **Recommendation:** A in the engine, with A2 drawing ∿ dimmed (marked "overridden by curve") while a curve exists, and B later as `:mode :offset`. A is the smallest and matches the fader rule; B fits on the same item later.

### D2: Q4, the stored value
- **Options:**
  - A. 0..1 of the declared range (plan).
  - B. Native units, clamped with `mod/within` at apply time.
  - C. Both (native plus normalized).
- **Pros:**
  - A: the index clamp, `layout/automation-points`, the gesture (value = −dy/h) and the normal form (`:set-automation-points` clamps to 0..1) work unchanged, with no effect spec in `timeline.model` or `layout`.
  - B: readable files (`1.0`, not `0.6` on -5..5); survives a range change by clamping; the apply step is one `mod/within`, as keyframes use (`effects.clj:142`).
  - C: none worth having.
- **Cons:**
  - A: the file is opaque on ranges that don't start at 0, and a range edit in code rescales every curve silently.
  - B: every drawing, gesture and normal-form step needs `[min max]`, from the curve's effect instance (find the instance in the show, then its `:effect-id`, then its spec), in `model`, `layout` and `gesture` (about 60 more lines over three files).
  - C: two truths that drift.
- **Recommendation:** A. No users, ranges are code, and it reuses every fader-curve path. The inspector and the point tooltip show the native value through the spec, which views already have.

### D3: when an effect's declared range changes
- **Options:**
  - A. Do nothing: curves rescale with the range (follows from D2 A).
  - B. Native storage clamps instead (D2 B).
  - C. A key that disappears or stops being numeric makes the curve inert (`automated-params` only acts on a declared `:float`/`:int` with both bounds).
- **Pros:** A has no code and no migration (AGENTS.md § No Users Yet). C is already in the plan's rule.
- **Cons:** A means a deliberate range change (-5..5 to -10..10) doubles every drawn value.
- **Recommendation:** A plus C, with a one-line note in C-2: "values are 0..1 of the range the effect declares when it plays".

### D4: where the value is applied
- **Options:**
  - A. `:param-automation` on the show's timing ctx, applied in `make-effect-transducer` (plan, minus `resolve-effect-params`: R1).
  - B. Fold it into `in-declared-ranges` (one pass over `:parameters`, the specs at hand, `:int` rounding there).
  - C. Rewrite the show's effects' `:params` in `cue-render` each tick.
- **Pros:**
  - A: no allocation without curves; reaches clip, track and folder chains through `clip-timing-ctx`'s `assoc`; never the grid (`grid-ctx` comes from `:global-ctx`).
  - B: the same reach as A, with no second walk and no spec seek per key; `identical?` holds when the ctx has no entry for this id.
  - C: none.
- **Cons:**
  - A: needs a `{key spec}` lookup (R7).
  - B: renames a private fn's job ("bounds and automation").
  - C: walks every clip, track and folder tree each tick; a new cue map per tick breaks the `identical?` checks (`index-replays`, the `playing-items` result); risks leaking into the editor.
- **Recommendation:** B: one pass, no spec seek, with the same reach and R-1 as A. Also `dissoc` the key in `stage-patterns`' timing and in `look-ctx` (R1, R5).

### D5: interpolation
- **Options:**
  - A. Linear only, with the third element "reserved" (plan).
  - B. Linear in A1, and fix the third element now as an `animation.interpolation` keyword (`:linear :exp-decay :exp-grow :ease-in-out :step`) for the segment to the next point, which is the keyframes' own "to the next" rule (`keyframes.clj:5-6`).
  - C. Ableton's continuous bend amount (a number -1..1) as the third element.
- **Pros:**
  - A: nothing to build.
  - B: A3 is about 15 lines in `curve-at` (one `Object[]` of the segment shapes, `apply-interpolation` on t), and it reuses the Ease curves the modulators and keyframes already use, with the same names in the UI.
  - C: matches Ableton's Alt-drag.
- **Cons:**
  - A: "reserved" invites C-2 churn later.
  - B: a fixed set of shapes (no free bend).
  - C: a new curve family to write and test; doesn't reuse `interpolation-fns`.
- **Recommendation:** B. Freeze the third element's meaning in C-2 now, since it costs nothing.

### D6: per-point modulators, keyframes and spatial keyframes under a curve
- **Options:**
  - A. The curve wins over all of them for its key, and other keys keep animating (plan, implied).
  - B. The curve wins over time modulators and time keyframes only; per-point and spatial sources keep theirs.
- **Pros:** A is one rule. With keyframes on, `user-params` is the keyframes' output alone (`effects.clj:305`), and the curve's `assoc` over it is uniform. A spatial keyframe's synthetic `:unified-keyframe-param` config (`:177-193`) is replaced by a number, which is cheaper.
- **Cons:** with A, a radial or point-index shape flattens while covered. B is two rules, and B is really D1's offset mode.
- **Recommendation:** A, stated in C-2 and §7.2 (add a per-point row and a spatial-keyframe row to the A1 table). Also decide Automate's start value for a keyframed parameter (M4).

### D7: does "byte for byte" R-1 still hold, and how is it pinned
- **Options:**
  - A. As written (A1.1: fixture plus the two goldens).
  - B. A plus a contact sheet of `recorded-show.edn` recorded before any code change, plus the transducer `identical?` test as the stated byte-for-byte pin.
- **Recommendation:** B (R8). The goldens exist, but neither renders a show that has a replay index.

## Missing decisions

- **M1.** One effect id held by several effects in one show (overdub `refresh-ids`, FX copies, hand edits): does the curve drive all of them (what the engine will do), or does normalize make ids unique? Recommend: all, documented in C-2.
- **M2.** Split, cut-out (Delete time, overwrite), comp and overdub copies (R4): does the partner curve split and relink, or unlink? Recommend split-and-relink for split and cut-out in A2. Comp and takes: the curve follows only when it sits on the same lane.
- **M3.** The span rule for param curves: bounded like faders (plan), or latched (hold the last value of the latest-started curve past its end, as an Ableton lane holds its last breakpoint)? Latch makes Q2's "modulator outside the span" moot. Recommend bounded, plus A2 extending a partner curve on a clip's `trim-end`, and a track curve made over `effective-length`.
- **M4.** Automate on a keyframed parameter: refuse, or start flat at the first keyframe's value (the transducer ignores `:params` while keyframes are on, so `reg/get-static-value` of `:params` is the wrong start)?
- **M5.** A recording pass: does a pass's `:quiet` ever silence param curves (today `:slots` names faders only)? Recommend never; say so in C-3.
- **M6.** Does the editor's slider drag (B4 live edit) on an automated parameter do anything while the curve covers it (Q3 says it edits the value "outside the curve", which a full-length curve leaves nowhere)? This is for the UI audit, but it decides whether D1 A needs a visible "overridden" state in A1's subs.
- **M7.** A separate `:param-index` vs `:params` inside `index` (R3). Recommend separate.
