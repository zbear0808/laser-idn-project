# Halve review 04: pure domain (animation, routing, timeline, vibes, triggers, djlink)

**Status:** Review (2026-12-12)   **Last verified against:** 5ef3d8be
**Depends on:** none   **Supersedes:** none   **Related findings:** consolidation 03 F1–F11, 04 #2/#5/#7/#8/#13/#14 (`plans/2026-12-07-consolidation-review/`); shrink 04 F2 (`git show cd9ee11f:plans/2026-12-09-shrink-review/00-overview.md`); `plans/2026-12-11-shrink-followups.md`

Paths are under `src/laser_show/` unless they start with `test/`, `resources/`, `plans/` or `docs/`. Line counts are non-blank lines (`grep -cv '^\s*$'`), the brief's measure.

## Start here

- **Slice today: 18,384 src lines** (animation 7,600; timeline 5,895; routing 2,645; vibes 1,897; djlink 182; triggers 165) **+ 198 resource lines** (`resources/effect-presets/*.edn`; the default show's 206 EDN lines are content the app opens, not counted as cuttable). Half is **≤ 9,290**, a saving of **≥ 9,290**.
- **The honest size.** Without feature cuts the slice shrinks by about **3,300 src (18 %)**, and 2,335 of that is one rule change: shorter docstrings (Q04-1). Literal copy-paste is nearly gone (a 4-line duplicate-window scan found 26 windows in 18k lines, most in effect and modulator registrations). Half is reachable only with K4: **docstrings + performance recording + vibe mode + zone patterns + automation** gets to **~9,100 (49 %)**, ~9,600 (52 %) with the strict docstring cap (§ 4).
- **The docstring finding is repo-wide.** 4,103 of the slice's 18,384 lines (22 %) are docstrings; in all of `src/` it is 12,857 of 71,011 (18 %). Capping them saves ~7,700 src repo-wide (~10,000 strict). Slices 02, 03 and 05 should count theirs from the same script (§ 2 K2-1).
- **Next is** the owner's answers in § 5. K1 and the non-docstring K2 items can start without them.

## 1. Summary by kind

| Kind | src | test (goes with it) | Notes |
|---|---|---|---|
| K1 delete what nothing needs | ~190 (+198 resource) | ~115 (+87 preset test) | No-op `set!` resets, test-only vars, the dead per-point fallback, unread effect metadata, unused presets |
| K2 same behaviour, less code | ~3,100 (2,335 of it docstrings, Q04-1 a) | ~0–150 | Docstring cap; modulator table; one-line effect params; generator kwargs; recording's double fold; small copies |
| K3 fewer tests | — | (slice 07) | Only the test lines that leave with a K1/K2/K4 src item are listed, so 07 doesn't count them twice |
| K4 feature cuts (owner) | up to ~6,700 in-slice for the recommended set (~9,850 repo src by file) | ~15,000 | Q04-2…Q04-12 |
| **Recommended path (Q04-1 a + Q04-2 a + Q04-3 a + Q04-4 a + Q04-5 a + K1 + K2)** | **~9,100 of 18,384 (49 %)** | **~15,300** | ~9,600 (52 %) with Q04-1 b |

Evidence: the counting commands are in § 6. `clj -M:callgraph dead` at 5ef3d8be (190 rows; 13 in this slice). The docstring counter is a 30-line Python regex over `(ns|defn|defn-|def|defmacro|defmulti|defonce) name "…"` that counts a docstring's non-blank lines beyond the def line; a `(def x "value")` is miscounted as a docstring, so read its numbers as ±3 %.

## 2. Findings

### K1: delete what nothing needs

| # | What (file:line) | Problem | Saves src / test | Sev |
|---|---|---|---|---|
| K1-1 | 31 trailing `(set! *warn-on-reflection* false)` / `(set! *unchecked-math* false)` lines in the slice (34 in `src/`), e.g. `animation/types.clj` last two lines, `animation/fit_guard.clj`, `animation/keyframes.clj`, `animation/param_curves.clj` | `clojure.lang.Compiler/load` binds both vars around each file, so a reset at the end of a file does nothing. The `true` lines at the top stay (the reflection check needs them). Check with `clj -M:<platform>:reflection` after the delete: the baseline must not move | 31 / 0 | Low |
| K1-2 | Test-only vars (`callgraph dead`): `effects/list-effects` (`animation/effects.clj:150`), `fit-guard/keep-mask` (`animation/fit_guard.clj:126`), `ilda/encode` (`animation/ilda.clj:366`, 21 test uses: tests compose `file-start`/`frame-section`/`file-end` as the export does), `compose/split-sides?` `cue-plan` `build` (`routing/compose.clj:145,171,211`: tests go through `projector-frame`), `tap-tempo/beats-per-minute` (`triggers/tap_tempo.clj:45`), `vibes.library/role-option?` (internal, `vibes/library.clj:347`) | Public src kept only for tests. Keep `recording/pass-spans` (`timeline/recording.clj:1583`) and `shows/invariant-violations` (`timeline/shows.clj:272`): they are oracles; moving them to `test-support` saves nothing | ~95 / ~10 (test helpers replace direct calls) | Low |
| K1-3 | The per-point interpreter fallback (consolidation 03 F5, **still open**): `effects.clj:597` `with-point-context` branch, `:318`, `:325` `:base-ctx`; `modulation.clj:77-112` `make-base-context`, `with-point-context` | Every per-point modulator registers a compiler, so the branch can't run. **60 Hz: needs evidence** (scorecard, effects contact sheet) | ~49 / ~20 | Med |
| K1-4 | Unread effect metadata (consolidation 03 F8, **still open**): `:timing` on 21 effects (`rg ':timing :' animation/effects/*.clj`), `timing-modes` and its check (`effects.clj:45`, `:135`), `:ui-hints :params`/`:corners`, `:default-mode :visual` | Nothing in `src/` reads them | ~45 / ~7 | Low |
| K1-5 | `resources/effect-presets/*.edn` + README (consolidation Q4, **still open**; only `test/laser_show/animation/effect_presets_test.clj` reads them) | Not loaded by the app | 198 resource / 87 | Low (owner already asked: consolidation Q4) |
| K1-6 | `triggers/janitor.clj` (5 lines, one caller `vibes/watchdog.clj:28,60,80`; consolidation 04 #14, **still open**) | A namespace for one predicate | ~4 / 0 | Low |

### K2: same behaviour, less code

| # | What (file:line) | Saving src / test | Effort, risk | Sev |
|---|---|---|---|---|
| K2-1 | **Docstrings, capped** (Q04-1). Slice: 881 ns-docstring lines over 67 namespaces, 3,222 var-docstring lines over 857 vars. Worst: `animation/effects.clj` 227 of 582 lines; `timeline/model.clj` 210; `routing/rig.clj` 184 of 668; `animation/show_time.clj` 181; `timeline/recording.clj` 181; `timeline/layout.clj` 149; `animation/cue_timing.clj` 133 of 335; `animation/ilda.clj` 130 (`encode`'s alone is 33 lines, `:366-398`); `animation/types.clj` 104 of 159. Per dir at cap (a) ns ≤ 4, var ≤ 2: animation −1,077, timeline −585, routing −380, vibes −245, djlink −38, triggers −10 | **−2,335** (cap a) / **−3,119** (cap b: ns ≤ 2, var ≤ 1) / 0 test (tests' own ns docstrings, 412 lines, are slice 07's) | M (mechanical but by hand: each kept sentence must still be true), low risk; `laser-show.comments-test` gets a length check (NEW) so they don't regrow | **High** |
| K2-2 | **Modulator registrations as one table** (consolidation 03 F2 + F3 + F6 + F7, **all still open**): 21 `reg/register-modulator!` calls at ~10 lines each (`animation/modulators.clj:137-360`), restating `:per-point? false`/`:retrigger?` defaults; the min/max/period prefix written 3× (`modulators.clj:42-44,52-54,63-65`); five interpreted per-point evaluators copying their compilers (`modulator_evaluators.clj:189-217` `eval-point-index`, `eval-pos-x` … vs `:318-371` `compile-pos-x` …); keyframe spatial position copied (`keyframes.clj:122` vs `modulator_evaluators.clj:251`); `modulator_defs.clj` (29) folded into the registry | ~265 / ~5 | S–M, low; pinned by `registry-property-test`, `modulation-test` | Med |
| K2-3 | **Effect parameter maps one per line**, Scale and Smart Size sharing theirs (consolidation 03 F1, **still open**: `animation/effects/shape.clj:29-47` vs `:109-127` still key-per-line) | ~205 / 0 | S, low (formatting; descriptors equal) | Med |
| K2-4 | **Shape generators' kwargs and `:or` layer** (consolidation 03 F4, **still open**: `animation/generators.clj:46,72,97,124,150,182,245,260,285` `:or` maps; `shape-generator->frame-generator`) | ~90 / ~3 | M, low; **60 Hz: needs evidence** | Med |
| K2-5 | **Recording's double fold** (consolidation 04 #2, **still open**: `pass-takes` `timeline/recording.clj:1037` and the `sp-*` fold `:1262-1465`) | ~80–110 / 0–150 | L, med; **needs evidence** (`draw-passes` on each redraw). Moot if Q04-2 a | Med |
| K2-6 | Small copies (consolidation 04, **still open**): MTC and CDJ chase loops share a body (`timeline/playback.clj:182-190` vs `:234-242`); `[:hit :accent :flash]` written 7× (`rg` count); `mark?` twice (`timeline/layout.clj:469`, `timeline/model.clj:901`); press predicate ×4 | ~45 / 0 | S, low; chase loop is 60 Hz (show clock): needs evidence | Low |
| K2-7 | `time.clj` (consolidation 03 F9): **mostly done** (the wave helpers are inlined in `oscillate`, `animation/time.clj:13`); only `period->frequency` (`:25`) is left, one caller | ~4 / 0 | S | Low |
| K2-8 | Re-exports of `targets` from `rig`/`zone-maps` (consolidation 03 F10): **done** (no `def … targets/` left in `routing/`) | 0 | — | — |

Rejected after reading: merging `routing/refs.clj` and `vibes/refs.clj` (both "every place that names X", but different places and rewrites; no shared walk beyond `u/mapv-same`); replacing the timeline normalizers (`timeline/model.clj:409-622`) with a schema check at load: they run after every edit too (`events/handlers/timeline.clj:698`), so they are invariants, not a file reader; a `cljfmt`/`zprint` fill pass over the slice (unmeasured; K2-3 is the only verified layout saving).

### K4: feature cuts (owner decides, § 5)

In-slice lines are this slice's src files only. "By file" totals add the views, handlers and tests whose file names belong to the feature (a lower bound: shared files such as `subs.clj`, `state/domains.clj`, `animation/show_time.clj`, `services/frame_service.clj` and the timeline views also lose code). Counted with one `git ls-files … | grep -cv` per group; the globs are in § 6.

| Q | Feature | In-slice src | Repo src by file | Test by file | Docs | Depends on it |
|---|---|---|---|---|---|---|
| Q04-2 | Performance recording: Record, Capture, takes and comp lanes, the replay of recorded presses, looks and fader curves (`timeline/recording.clj`, `takes.clj`, `replay.clj`; take normalizers and ops in `timeline/model.clj:445-555,967-1182` ~315) | 2,284 + ~315 | 2,718 + ~315 | 5,570 | `docs/RECORDED_SHOWS.md` | Nothing outside it; it depends on vibes (it records the vibe pads) |
| Q04-3 | Parameter automation: clip envelopes, track/folder param curves, fader curves (`timeline/automation.clj`, `animation/param_curves.clj`, `timeline/model.clj:556-579,1264-1353` ~110) | 594 + ~110 | 646 + ~110 | 707 | RECORDED_SHOWS C-4 | Replay's fader curves (gone with Q04-2) |
| Q04-4 | Vibe mode: the five keys, vibes library, tap reactions, faders, auto-advance, stuck-key watchdog (`vibes/*`, `animation/pulses.clj`, `triggers/shuffle_bag.clj`) | 2,234 | 3,647 | 5,285 | — | Q04-2 (records the vibe pads). Pulses also carry cue starts and the Zone step key (`routing/zone_patterns.clj:45`, `routing/zone_remap.clj:94`): cutting vibes keeps a ~60-line pulse core, or cuts with Q04-5 |
| Q04-5 | Zone patterns, step grid, Reroute, pattern pads and zone-map pads (`routing/zone_patterns.clj`, `zone_remap.clj`, `step_grid.clj`, `pad_timing.clj`, `animation/effects/zone.clj`) | 1,079 | 2,837 | 3,450 | — | `routing/refs.clj` pattern sites (~100 lines go with it), vibe reactions (`vibes/reactions.clj`) |
| Q04-6 | Laser halves: a middle laser split into left/right halves (`routing/rig.clj:248-259,343-365,381-386`; `routing/compose.clj:135-210` L/R plan and `fit-region`) | ~150 (estimate) | ~250 (estimate) | ~400 (estimate) | — | Target sides (`:side`) in `routing/targets.clj` |
| Q04-7 | Keyframe modulators (`animation/keyframes.clj`, `interpolation.clj`, `:unified-keyframe-param` in the evaluators, the keyframe editor views) | 261 + ~80 | 1,286 | 913 | — | Nothing |
| Q04-8 | Per-point modulators (pos-x, pos-y, radial, point-index, angle: `modulators.clj:264-318`) and the per-point compile path (`modulation.clj`, `effects.clj` resolver) | ~400 (estimate, after K1-3/K2-2) | ~450 | ~300 | — | Keyframes' spatial mode (Q04-7) |
| Q04-9 | Text preset and the Hershey font (`animation/text.clj`, `animation/fonts/hershey_simplex.clj`) | 313 | 313 | ~150 | — | Nothing |
| Q04-10 | ILDA export (keep import and playback): `ilda.clj` writer half (`:203-407`, ~180 incl. `encode`), `views/dialogs/ilda_export.clj`, `services/offline_render.clj` export path | ~150 | ~450 (estimate) | ~500 | — | Nothing |
| Q04-11 | Fit guard and Decimate (`animation/fit_guard.clj`, `animation/effects/points.clj`): below a laser's minimum fps it draws fewer points, then dims | 366 | 366 | 590 | — | `routing/rig.clj`, `backend/multi_engine.clj`: **near the safety stage** (it protects the scanners) |
| Q04-12 | The whole timeline (with the Shows library, timecode chase, CDJ follow, rekordbox import) | 5,895 | 11,042 + rekordbox/djlink 3,028 + timecode 1,147 | 13,058 + 2,669 + 902 | RECORDED_SHOWS | Q04-2, Q04-3, rekordbox, MTC/LTC, CDJ follow |

Activity, for weight (commits since 2026-11-01): `timeline/recording.clj` 59 (first 2026-12-04), `vibes/` 72, `routing/zone_patterns.clj` 26, `timeline/shows.clj` 23, `animation/text.clj` 3 (first 2026-12-08). These are new, still-moving features; nothing in the code says which the owner plays on stage.

## 3. Proposed work

### Quick wins (S, low risk, no owner answer needed)
1. K1-1 `set!` resets (−31), with the reflection check.
2. K1-4 effect metadata + K2-3 one-line parameter maps, one commit (−250).
3. K1-2 test-only vars (−95 src).
4. K1-6 janitor, K2-7 `period->frequency` (−8).

### Medium (S–M)
5. K2-2 modulator table, then K1-3 the fallback it makes impossible (−314; K1-3 needs the scorecard and the effects contact sheet).
6. K2-1 docstring cap, per directory, after Q04-1 and after any K4 cut lands (so no one trims a docstring of a file about to go). One lane per directory; each lane rereads every docstring it keeps.
7. K2-6 small copies (−45; chase loops need evidence).

### Larger (owner)
8. The K4 cuts in § 5, each its own branch, in the order Q04-2 → Q04-3 → Q04-4 → Q04-5 (each later one is smaller once the earlier is gone). Each cut deletes its tests, its docs section, its saved keys (`state/domains.clj`, `state/persistent.clj`) with no migration (AGENTS.md § No Users Yet), and the `open-sweep-test` fixture fields.
9. K2-4 generators and K2-5 recording double fold only if their features stay (K2-5 is moot under Q04-2 a). Both need evidence.

## 4. Reaching half, and what it costs

| Path | In-slice src saved | % of 18,384 | What a user loses |
|---|---|---|---|
| K1 + K2 only, Q04-1 a | ~3,300 | 18 % | Long docstrings |
| **Recommended:** Q04-2 a + Q04-3 a + Q04-4 a + Q04-5 a, then K1 + K2 on what is left (docstring cap a on the remaining 12,193 lines saves 1,619, not 2,335) | 6,191 by file + ~440 in `model.clj` + 1,619 + ~770 ≈ **9,000–9,100** | **49 %** | Recording a performance; automation lanes; vibe mode; zone patterns and step grid |
| Same with Q04-1 b (cap b on the rest saves 2,135) | ≈ 9,600 | 52 % | + one-line docstrings |
| Alternative: Q04-12 (whole timeline) + Q04-1 a on the rest (1,750) + K1/K2 (~700) | ≈ 8,350 | 45 % | The show timeline and everything that follows a DJ |

Smaller cuts (Q04-6…Q04-10) add 150–400 each; they don't reach half alone. The safety stage (`animation/safety.clj`, `animation/test_pattern.clj`'s clamp) is not touched by any item; Q04-11 is the only item near it.

## 5. Questions for the owner

- **Q04-1. How long a docstring may be.** About a fifth of the pure code is docstrings: many restate the code, cite plan sections or carry a design essay (the ILDA writer's is 33 lines). (a) ★ A namespace docstring of at most 4 lines and a public fn's of at most 2; a contract that must survive goes into the doc it cites (`docs/RECORDED_SHOWS.md`, `docs/OUTPUT_DRIVERS.md`) or is dropped when the code says it; `comments-test` enforces it (slice −2,335; ~−7,700 across `src/`). ★ because a reader keeps the one sentence that says what a fn is for, and loses only what the code and the plans already say. (b) At most 2 and 1 lines (slice −3,119; ~−10,000 across `src/`); some contracts become a fn name or a test. (c) Keep them. Blocks K2-1.
- **Q04-2. Performance recording.** Record and Capture write what you play on the vibe pads into a show as takes you can comp, and the show replays your presses, looks and faders. Without it, shows are built by hand on the timeline. (a) ★ Delete it all (−~3,070 src, −5,570 test, `docs/RECORDED_SHOWS.md` C-1…C-3); git keeps it. ★ because it is the single biggest pure subsystem (1,588-line `recording.clj`), it is two weeks old, and it is the cut that makes half reachable. (b) Keep Record, delete takes and comp (each pass replaces the lane; ~−800 src, ~−1,800 test, estimate). (c) Keep it. Blocks Q04-3's size and K2-5.
- **Q04-3. Parameter automation.** Envelopes on clip effects and curves on track and folder effects move a parameter over a show. Without it a parameter is fixed per clip, or moved by a modulator. (a) ★ Delete it (−~740 src, −707 test), because modulators already move parameters over time and it rides on the timeline views Q04-2 thins. (b) Keep it.
- **Q04-4. Vibe mode.** The five keys (HIT, ACCENT, FLASH, VIBE, BLACKOUT) over a library of vibes, with tap reactions, two faders, auto-advance and the stuck-key guard. Without it you play the cue grid and the pattern pads directly. (a) Delete it all (−~3,650 src by file, −5,285 test; BLACKOUT moves to the grid's own key, which the safety rules require to stay). (b) ★ Keep the five keys and the library, delete auto-advance, tap reactions and the second fader (−~550 src, −~700 test, estimate). ★ because vibe mode is the app's live-performance mode and the most-changed area (72 commits this month), so it is likelier to be played than the rest; (a) is the price of a full half (§ 4). (c) Keep it.
- **Q04-5. Zone patterns and the step grid.** Effects that move a cue's pictures between lasers on the beat or on a press, the step-grid sequencer of which zones light, and the pattern and zone-map pads. Without it a cue draws on its target's lasers, and changing that is a cue change. (a) Delete it all (−~2,840 src by file, −3,450 test). (b) ★ Keep the zone-pattern effect and its editor, delete the step grid and the pads (−~1,400 src, −~1,700 test, estimate), because a multi-laser show without any movement between lasers loses a lot, while the step grid duplicates what a pattern already does. (c) Keep it.
- **Q04-6. Laser halves.** A middle laser can draw the left half of one picture and the right half of another. (a) ★ Delete it (−~250 src, −~400 test, estimate): the rarest rig shape here. (b) Keep it.
- **Q04-7. Keyframe modulators.** Set exact values at points of a period (or across a frame) with curves between. (a) Delete them (−~1,290 src, −913 test). (b) ★ Keep them: they are the oldest modulator (2026-01) and the editor users reach most often after the waves. Blocks Q04-8's (a).
- **Q04-8. Per-point modulators.** Position X/Y, radial, point index and angle vary a parameter across one frame's points (e.g. a rainbow along a line). (a) Delete them and the per-point compile path (−~450 src, −~300 test), and colour gradients go. (b) ★ Keep them; do only K1-3 and K2-2, because "colour along the shape" is a staple laser look.
- **Q04-9. Text preset.** Draws a word or scrolls a line in a single-stroke font. (a) ★ Delete it (−313 src, −~150 test): five days old, three commits. (b) Keep it.
- **Q04-10. ILDA export.** Writes a cue's frames as an `.ild` file. (a) Delete export, keep import and playback (−~450 src, −~500 test). (b) ★ Keep it: ILDA is the exchange format other laser software reads.
- **Q04-11. Fit guard and Decimate.** When a laser can't scan a frame at its minimum fps, the app thins the frame, then dims it. (a) Delete them (−366 src, −590 test): a dense frame would then flicker or overdrive the scanners. (b) ★ Keep them: they protect hardware, next to the safety stage; a cut needs a `Safety-reviewed:` decision.
- **Q04-12. The whole timeline.** Shows on a timeline, the Shows library, following MIDI/LTC timecode or the CDJs, and the rekordbox import. (a) Delete it (−~15,000 src by file, −~16,600 test). (b) ★ Keep it: it is how a planned show is played, and every other cut here is smaller.

Reply all ★, or name the ids you'd change.

## 6. Order, dependencies, and how the numbers were made

- **Order:** Quick wins first (no owner). Then the K4 cuts the owner picks, largest first. Then K2-2/K1-3. The docstring cap (K2-1) last, on what remains. Slice 03 (`state/domains.clj`, `persistent.clj` saved keys), 02 (the views of each cut) and 06/07 (their tests) each take their part of a K4 cut in the same branch: one branch per cut, across slices.
- **Other slices:** 01 owns the feature inventory; Q04-2…Q04-12 are this slice's view of it, with in-slice numbers 01 can reuse. 07 owns the tests these cuts take; the test numbers here are "by file" so 07 doesn't double count. K2-1's script applies to 02, 03, 05.
- **60 Hz items needing evidence:** K1-3, K2-4, K2-5, K2-6's chase loop.
- **Counting:** per group, `git ls-files <globs> | grep -E '\.(clj|edn)$' | xargs grep -cv '^\s*$'`. Groups: recording = `timeline/{recording,takes,replay}.clj`, `events/handlers/recording.clj`, `views/components/visual_editors/timeline/recording.clj`, `test/…/timeline/{recording*,takes*,pre_takes/*,replay_test}`, `test/…/services/show_clock_replay_test.clj`, `test/…/events/recording_handlers_test.clj`, `test/…/ui_test/{timeline_record,takes}_test.clj`; vibes = `vibes/*`, `animation/pulses.clj`, `triggers/shuffle_bag.clj`, `views/tabs/vibes.clj`, `views/components/vibe_*`, `events/handlers/vibes*`, and their tests; zone patterns = `routing/{zone_patterns,zone_remap,step_grid,pad_timing}.clj`, `animation/effects/zone.clj`, every `*zone_pattern*`, `*step_grid*`, `*pattern_pads*`, `*zone_map*` in `src` and `test`; automation = `timeline/automation.clj`, `animation/param_curves.clj`, `timeline/param_readout.clj`, their tests; timeline = `timeline/*`, every `*timeline*` and `visual_editors/timeline/*`.

## Verification (2026-12-12)

- K2-1 docstrings: **confirmed** (2,310 / 3,091; src-wide 7,768 / 10,058; `verify-a.md`).
- Trailing `set!` lines: **confirmed**, 34 in src, 1 in test; nothing depends on them (`verify-b.md` 5).
