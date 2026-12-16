# Scanner tuning: colour shift, holds at corners and line ends, and jump points, per laser

**Status:** In progress (P0 `f73e2226`, P1 `4b439b7a`, deslop `5df84b6d`; P2 blocked on ST-1's safety-stage yes)   **Last verified against:** 03659721
**Depends on:** none   **Supersedes:** none   **Related findings:** beyond-gaps BG-1; alpha-readiness 04 F4 (`plans/2026-12-13-alpha-readiness-review/04-missing-features.md:32-37`); manual-checks H1 step 3 Z1 (`edge-dwell`, overshoot) and H14 (`plans/2026-11-25-manual-checks.md:53-54`, `:198`)

Paths are under `src/laser_show/` unless they start with `test/`, `plans/`, `docs/` or `dev/`. **NEW** marks what doesn't exist yet. The frozen part (the settings, the rules, frame examples, invariants and pins) is [01-contract.md](01-contract.md).

## Start here

**Answered (owner, 2026-12-15):** "let's implement each of these": every ★ is taken. ST-1 adds a stage on the path into `guard-safety`, so the owner's explicit yes is asked for separately. Lane: `scanner-tuning/p0-p2`, worktree `../laser-idn-worktrees/scanner-tuning-p0p2`.

**Done:** P0 `f73e2226`: `sent-frames-golden-test` and `test-resources/sent-frames/golden.edn`, plus `fit-guard-test/guard-at-30000-pts-before-tuning-test`. P1 `4b439b7a` (deslop `5df84b6d`): `animation/scanner_tuning.clj` and `scanner-tuning-test`, which checks A–F and T-1, T-3…T-8. What was built, the test runs and the deviations (beat 12.75 added to P0) are in [as-built-p0-p1.md](as-built-p0-p1.md). **Next is** P2, once the owner says yes to ST-1. It changes `backend/multi_engine.clj` `show-frame` (`:146-171`) and the fit guard's reserve, and its commit carries `Safety-reviewed: scanner-tuning ST-1, owner <date>`.

**What this plan is:** a per-laser stage that changes point timing so real galvos stop drawing tails and rounded corners. It holds the beam still at sharp corners and at the ends of lines, holds it dark at both ends of a jump, adds dark points along long jumps (more for a longer jump and a faster scan rate), and sends colours a little later than positions (colour shift) so the light meets the mirrors. Every setting is 0 by default, and at 0 a laser draws exactly as today. P0 and P1 are built (pins, and the stage on its own); nothing is wired yet.

**Tier 2:** it adds a saved key to the rig file (`[:projectors id :scanner]`) and a stage on the path into the safety zone (`backend/multi_engine.clj`). The zone stays the last stage and no limit's value changes (AGENTS.md § Safety Stage). ST-1's answer is the owner's yes for the new stage; P2's commit carries `Safety-reviewed: scanner-tuning ST-1, owner <date>`.

| Phase | What the user gets | Size |
|---|---|---|
| P0 | Nothing visible. A golden of every sent frame for presets, ILDA files, a join, a corner pin and two zones, recorded on today's code | S |
| P1 | Nothing visible. The pure stage `animation/scanner_tuning.clj`, with its examples and invariants as tests | M |
| P2 | Tuning runs on each laser between its calibration effects and its safety zone; the fit guard leaves room for it; `.ild` export gets it. All-0 settings pass the P0 golden unchanged | M |
| P3 | SCANNER TUNING on the Projectors tab (five µs fields, each with its points at the laser's scan rate); saved in the rig file and a show's copy; Use the show's setup brings it; the card shows the points it adds | M |
| P4 | The no-hardware checks: a model galvo for contact sheets, the sheets before and after, an output-watch run, the manual check H25, and the known-issue line updated | S–M |

### Questions for the owner

- **ST-1 · Where tuning runs.** Tuning has to run after everything that adds or takes away points, or the colour shift slides off its points; and before the safety zone, or a shifted colour could light a point the zone blanked. ★ **A: a fixed stage on each laser, after its calibration effects and before its safety zone**, set on the Projectors tab next to the fit guard. Nothing can be put after it by mistake, it knows the laser's scan rate, and the fit guard can read its settings. Cost: a new Projectors-tab section and a new saved key. *B:* a calibration effect in the laser's chain, as F4 suggested. It could be placed before Decimate or Corner Pin, which would then change its counts; it needs its own copy of the scan rate, as Decimate has (`animation/effects/points.clj:15`); and it can be modulated or switched off by accident. (After the zone isn't offered: it breaks "the zone is last".) Blocks P1–P3.
- **ST-2 · Units.** A galvo's lag and settling are times, so a shift of 3 points is right at 30 000 pts/s and wrong at 15 000. ★ **A: microseconds, turned into points from the laser's scan rate**; each field shows "= 3 pts". A scan-rate change keeps the tuning right. Cost: BEYOND users think in points. *B:* points at the laser's rate: retune after every scan-rate change. *C:* points at a reference rate, scaled to the real one (BEYOND's way for its colour shift): a hidden reference rate to explain. Blocks P1.
- **ST-3 · Point budget.** Tuning adds points; the fit guard thins a busy frame so the laser stays above its minimum fps. ★ **A: the fit guard leaves room for tuning.** It counts the points tuning will add and thins the content by that much more, so the minimum fps still holds. Cost: busy frames lose a few more content points. *B:* tuning adds on top: the minimum fps no longer holds when tuning is on, and the card turns amber. Blocks P2.
- **ST-4 · .ild export.** Export already writes a laser's frames as it is sent them, calibration and zone included (`services/offline_render.clj:135-141`). ★ **A: export applies tuning too.** The file plays right on that laser from other software (H19). Cost: it's tuned for that laser's galvos. *B:* leave it out: a flag through `projector-frame`, a safety-stage fn, and export no longer equals "as sent". *C:* a checkbox in the export dialog: B's cost plus a control. Blocks P2.
- **ST-5 · Which way colours move.** ★ **A: later only** (0 and up). Galvos lag the laser's modulation; BEYOND's shift only goes this way too (clamped to 0–47 points). One hold rule. *B:* later or earlier, for a laser whose modulation is slower than its galvos: a second hold rule (at line starts) and its tests. Blocks P1.
- **ST-6 · The jump back to the frame's start.** A frame is drawn again and again, so its last point jumps back to its first (`docs/OUTPUT_DRIVERS.md:150`, C-12). A line drawn left to right jumps the full width back every frame, in one step today. ★ **A: tuning treats it as a jump**: holds and jump points at the end of the frame, toward its first point. Cost: a few points per frame; when the next frame starts somewhere else, its last step is a short jump. *B:* leave it as one step (BEYOND adds a return only to reach its minimum point count). Blocks P1.
- **ST-7 · The zone's own hold (`edge-dwell`).** The safety zone holds the beam still, dark, for `edge-dwell` samples (1, `animation/safety.clj:25`) at each end of a jump that crosses a blocked area; H1 Z1 is to set it on hardware. Tuning's holds come before the zone, so the zone's 1 adds to them. ★ **A: leave `edge-dwell` at 1 here**, and run H1 Z1 with tuning off and on. *B:* make the zone's hold per laser, at least the colour shift's points: a safety-stage change with new safety tests, and it repeats what tuning's holds already do. Blocks nothing unless B (then a P5 in the safety stage).

Reply all ★, or name the ids you'd change.

## 1. Current behaviour (file:line)

**The output path, per laser, per frame** (the engine thread, at most one frame per show-clock tick, 60 Hz):

1. `services/frame_service.clj:454-462` `laser-frame`: the laser's composed frame (`routing/compose.clj`) goes through `fit-guard/guard` (`animation/fit_guard.clj:191-220`) with the laser's `:scan-rate` and `:fit` from the routing's `:outputs` (`routing/rig.clj:401-424`; `:scan-rate` at `:418`, `:fit` at `:419`).
2. `backend/multi_engine.clj:146-171` `show-frame`: the guarded frame goes through the laser's calibration chain (`apply-projector-effects`, `:67-78`) inside the fn handed to `guard-safety` (`:93-102`), which runs `safety/apply-safety` (`animation/safety.clj:325-342`) on the result, last. The fit record is recounted to what calibration left (`fit-guard/recount`, `:169`; `fit_guard.clj:222-236`).
3. `backend/streaming_engine.clj:355`: `frame-rules/sanitize-frame` (`idn/frame_rules.clj:42-58`) drops bad points, puts a dark copy in front of a lit first point, and cuts to the driver's limit (C-12). The IDN driver sends the frame with a duration of its point count over the scan rate (`idn/stream.clj:351-358`).

**Point timing today:**
- A join between two frames adds one dark point at the end of the first and one at the start of the second (`animation/frames.clj:8-28`). This is the only blanking the app adds. H1 says "Each jump gets 2 blank points" (`plans/2026-11-25-manual-checks.md:45`).
- The generators space points evenly along each side (`animation/generators.clj:29-42`). Each side emits both of its ends, so a polygon's corner is drawn twice: one lit sample standing at the corner, no more (`generate-square`, `:83-102`). There is no other corner dwell.
- The calibration effects are RGB Curves and Axis Transform (`animation/effects/calibration.clj:53`, `:77`), Corner Pin (`animation/effects/shape.clj:189`) and Decimate (`animation/effects/points.clj:67`). None changes when colours come relative to positions, or adds points on a jump.
- The safety zone adds holds only around a jump that crosses something not allowed (`hold-dark-jumps`, `safety.clj:294-312`), `edge-dwell` = 1 sample each side.
- An ILDA file's points play as they are; a file made with its own dwell keeps it.
- `.ild` export writes `offline-render/sent-frame` (`services/offline_render.clj:135-141`): `projector-frame`, then the sanitizer, so the laser's calibration and zone are in the file (`test/laser_show/services/offline_render_test.clj:68`, `ilda-export-is-the-laser-as-it-is-sent-test`).
- The fit guard's budget is ⌊scan-rate / min-fps⌋ (`fit_guard.clj:46-51`). It never removes a dark point, a lit run's ends, a same-place point or a corner sharper than 45° (`keep-mask`, `:109-114`; `corner-cos` 0.7071, `:64`).

**Where the settings would be saved:** `[:projectors id]` is saved whole in the rig file and in a show's `hardware.edn` copy, with undo (`state/domains.clj:503`; rig paths `state/rig_file.clj:14-20`). Its keys are listed in `state/domains.clj:273-277` and `docs/OUTPUT_DRIVERS.md:337-354` (§1.14). The fit guard's `:fit` is the precedent: read through `fit-guard/settings` (`fit_guard.clj:32-44`) into the routing, edited by `:projectors/set-fit` (`events/handlers/projector.clj:493-500`, routed at `:771`), shown by `fit-guard-section` (`views/tabs/projectors.clj:311-357`).

**What BEYOND does** (for comparison, not the requirement; proj-beyond-fb `beyond58/docs/`):
- A projector file holds `ColorShift` (points), `ShutterDelay` and `KeepShutterOpen` (a mechanical shutter), the inter-section blanking (`TransFixed`, `TransDens`, `TransFixCount`, `TransStart`, `TransEnd`) and an optimizer block `TlaOptimizeParam` (`projector-calibration-files.md` §2.2 tags 13, 28, 56, 57; §2.5): lit and blank point spacing, sine easing, corner repeats scaled by the turn or by an angle table, and repeat counts at the start and end of lit and blank moves.
- Its FB4 path delays colours through a FIFO primed with zeros and adds that many trailing samples at the last position to drain it; the shift is scaled by the section's rate over the default rate and clamped to 0–47 (`fb4-scanner-samples.md`, "Section rate and shift" and "Channel bytes"). Between sections it adds a dark bridge: repeats at the old end, sine-eased interior points (a fixed count or one per spacing, at most 128), repeats at the new end. Its regular optimizer adds corner repeats as `Round(turn/π × AngleRep)` where both legs are long enough.
- Two optimizers exist and give different points for the same input (`fb4-alternate-optimizer.md`: 5 records against 4 for two dots). There's no single "right" expansion to match.

## 2. Root cause

Nothing on the output path knows how a laser's galvos move. Every stage treats a sample as instant: the beam is assumed to be at a point the moment it's sent there and the colour to light it at once. Real mirrors lag the command by a time (a few hundred µs is the usual figure; *unverified* here, H25 measures it), take time to stop at a corner, and take longer to cross a long jump. So the light comes on before the mirrors arrive (tails at line starts, light along the jump), corners are cut (rounded), line ends fall short, and a long jump in one step rings. The fix belongs per laser and after every stage that adds or takes away points, because the same frame needs different timing on different galvos and at different scan rates.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `fit-guard/settings` and `defaults` (`animation/fit_guard.clj:13-44`) | The pattern for `scanner-tuning/settings`: one defaults map, each value read with `cue-timing/finite-in` (`animation/cue_timing.clj:56`) |
| `fit-guard/corner-cos`, `same-place` (`fit_guard.clj:62-65`) | One meaning of "corner" (sharper than 45°) and "same place" (1e-6) for both stages; made public |
| `fit-guard` `shares` (`fit_guard.clj:134-142`) | Splits a jump's added points across its moves by length (largest remainder); made public |
| `fit-guard/guard` and `recount` (`fit_guard.clj:191-236`) | Extended: the guard leaves room for tuning (ST-3), recount counts tuning's points apart |
| `rig/routing` `:outputs` (`routing/rig.clj:401-424`) | Carries each laser's normalized `:scanner` beside `:fit`, so the guard and the engine read one tick's settings |
| `show-frame` and `guard-safety` (`backend/multi_engine.clj:93-102`, `:146-171`) | Tuning runs inside the fn `guard-safety` already wraps, after `apply-projector-effects`; `guard-safety` and `projector-frame` are unchanged |
| `output-errors/report!` and the card's error list (`backend/output_runtime.clj:200`) | A tuning failure is reported under `[:scanner-tuning id]` and the frame goes on untuned, as a failing calibration effect does (`multi_engine.clj:67-78`) |
| `offline-render/sent-frame` (`services/offline_render.clj:135-141`) | Export gets tuning with no change (ST-4 A) |
| `:projectors/set-fit` and `fit-guard-section` (`events/handlers/projector.clj:486-500`, `views/tabs/projectors.clj:297-357`) | The pattern for `:projectors/set-scanner` and the SCANNER TUNING section; the rate comes as `projector-basic-settings` gets it (`views/tabs/projectors.clj:162-165`) |
| `rig-file` `setup-differs`, `use-show-setup` (`state/rig_file.clj:247-263`, `:307-322`) | `:scanner` counts as calibration in the report and comes over with Use the show's setup |
| `rig-shows/digest` (`test/laser_show/test_support/rig_shows.clj:76-83`), `record-golden!` pattern (`test/laser_show/routing/rig_shows_test.clj:53-63`) | P0's golden of sent frames |
| `contact-sheet` stages (`test/laser_show/test_support/contact_sheet.clj:100-136`), `output-watch/watch!` (`dev/laser_show/output_watch.clj:117`), the fake DAC on idn-mock-receiver (`test/laser_show/backend/engine_wire_test.clj:110`) | P4's checks |

**NEW namespaces:** `laser-show.animation.scanner-tuning` (the stage: a whole-frame pass that no point effect can do, needed by both the routing and the engine, pure) and `laser-show.test-support.galvo` (a model mirror for the sheets and one test; test code only).

## 4. Changes per namespace

### P0 · Pins (no behaviour change)
- `laser-show.backend.sent-frames-golden-test` (**NEW**, `test/laser_show/backend/sent_frames_golden_test.clj`): the fixtures of 01-contract.md §7 played with `offline-render/cue-ticks` (`services/offline_render.clj:123`) and sent with `sent-frame`, each frame digested; `record-golden!` writes `test-resources/sent-frames/golden.edn` (**NEW**) from today's code. Never rewritten to pass.

### P1 · The stage (pure, no wiring)
- `laser-show.animation.scanner-tuning` (**NEW**, `animation/scanner_tuning.clj`):
  - `defaults`: every setting 0.
  - `(settings m)`: m over the defaults, each clamped to its range and rounded to whole µs; a bad value takes its default (01-contract.md §1).
  - `(counts settings scan-rate)`: `{:shift :corner :line-end :jump-hold :jump}` in points (§2).
  - `(tune frame settings scan-rate)`: the tuned frame (§3). The same frame (`identical?`) when every count is 0, no point is lit, or a point isn't five finite numbers (R0).
  - `(added frame settings scan-rate)`: how many points `tune` adds, without building the frame. `tune` and `added` share one private planning pass, so they can't disagree.
- `laser-show.animation.fit-guard` (existing): `corner-cos`, `same-place` and `shares` become public (`fit_guard.clj:62-65`, `:134`). No behaviour change.

### P2 · Wiring
- `laser-show.routing.rig` (existing, `routing/rig.clj:417-423`): each output gets `:scanner (scanner-tuning/settings (:scanner p))`.
- `laser-show.services.frame-service` (existing, `services/frame_service.clj:454-462`): `laser-frame` passes `(scanner-tuning/added frame scanner scan-rate)` to the guard as its reserve.
- `laser-show.animation.fit-guard` (existing): `guard` takes `reserve` (points tuning will add; `fit_guard.clj:191`): it thins to `budget − reserve`, never under the point floor, and counts the reserve in `:est-fps` and `:guard-fps`; the record gets `:tuning-points`. `recount` takes `tuning-points` (`:222`): `:points` is the sent count, `:reduced-pct` compares content points only. With 0 both behave as today. Callers: `frame_service.clj:461`, `multi_engine.clj:169`, and the tests that call them (`fit_guard_test.clj:35`, `:228-262`, `:315`; `output_lifecycle_test.clj:364`, `:394`).
- `laser-show.backend.multi-engine` (existing, `show-frame` `:146-171`): inside the fn given to `guard-safety`, after `apply-projector-effects`, the frame goes through **NEW** private `tune-frame` (catches a throw: reports `[:scanner-tuning id]` and returns the untuned frame; reports ok otherwise). The record is recounted with the tuned count and the points tuning added. `guard-safety`, `projector-frame`, `engine-inputs` and `test-pattern-frame` don't change; the test pattern isn't tuned (§9).
- `laser-show.backend.output-runtime` (existing, `:200`): `:scanner-tuning` joins the error keys a card shows.
- `test-resources/sent-frames/tuned-golden.edn` (**NEW**): the P0 fixtures with the tuning of 01-contract.md §7, recorded once P2 is green.

### P3 · Saved and edited
- `laser-show.events.handlers.projector` (existing): **NEW** `:projectors/set-scanner` `{:projector-id :key :value}` beside `set-fit` (`:486-500`, routed at `:771`): `(settings (assoc current key value))` written to `[:projectors id :scanner]`; a missing projector, an unknown key, a non-finite value or no change leaves state alone (no undo step).
- `laser-show.events.handlers.history` (existing, `:260`): label `:projectors/set-scanner "Change Scanner Tuning"`. Not on the show lock's list, as `set-fit` isn't (`events/show_lock.clj:28-34`).
- `laser-show.views.tabs.projectors` (existing): **NEW** `scanner-tuning-section` after `fit-guard-section` (placed at `:584`): five whole-µs fields (`#projector-scanner-color-shift-us`, `-corner-us`, `-line-end-us`, `-jump-hold-us`, `-jump-us`), each with its points at the rate the laser runs at (`scan-rate/of-projector`, `output/scan_rate.clj:45`, as `:165` gets it), and a note: "Times in µs. At 0 the laser draws as today."
- `laser-show.views.components.load-warning` (existing, `:50-58`) and `output-runtime/load-of` (`:178-191`): the card's line adds "+N pts tuning" when tuning adds points.
- `laser-show.state.rig-file` (existing): `setup-differs` (`:247-263`) counts a different `:scanner` as `:calibration`; `use-show-setup` (`:307-322`) brings the show's `:scanner` (or removes it) with its zone and chain. `bring-lasers` (`:159-178`) already brings it with the rest of the projector.
- `state/domains.clj:273-277` and `docs/OUTPUT_DRIVERS.md` §1.14 (`:341-354`): a `:scanner` row.
- `test/laser_show/services/open_sweep_test.clj:76-81`: one fixture projector gets a `:scanner` map, so its numbers are swept.

### P4 · Checks
- `laser-show.test-support.galvo` (**NEW**, test code): `(trace frame scan-rate lag-us)`, where a first-order mirror following the frame puts each sample's colour, drawn twice so the wrap settles; `(stray trace frame eps)`, how many lit samples land farther than eps from the frame's own lit path.
- `laser-show.test-support.contact-sheet` (existing, `:100-136`): a `:galvo` stage, the sent frame through `galvo/trace`.
- `plans/2026-11-25-manual-checks.md`: **NEW** H25 (01-contract.md §9); H1 step 1's "2 blank points" line says "with tuning off".
- `INSTALL.md:78`: the known issue becomes "Scanner tuning is off until you set it; set it per laser with a test pattern (Projectors tab)". `README.md:112`: the calibration list adds Scanner tuning.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:projectors id :scanner]` **NEW** `{:color-shift-us :corner-us :line-end-us :jump-hold-us :jump-us}` | Document: the rig file and a show's `hardware.edn` (`state/domains.clj:503`) | `:projectors/set-scanner` (P3); `rig-file/use-show-setup`, `set-up-from-show`, `import-new-lasers` (`state/rig_file.clj:159-322`) | Undo yes; never unsaved: the rig file saves itself (`state/history.clj:161-168`, `events/handlers/rig_autosave.clj:34-45`) |
| routing `[:outputs id :scanner]` **NEW** | Derived each tick by `rig/routing`, inside the show clock's snapshot | `routing/rig.clj:401` | No |
| fit record `:tuning-points` **NEW** | Frame meta on the engine thread, then `[:output :status]` through `load-of` (`backend/output_runtime.clj:178`) | `fit-guard/guard`, `recount` | No |
| `[:scanner-tuning id]` **NEW** | `backend.output-errors` (runtime) | `multi-engine` `tune-frame` | No |

The UI reads the projector map it already gets (`views/tabs/projectors.clj:584`) and the driver descriptor through `projector-subs/driver-descriptor` (`subs/projectors.clj:140`).

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:projectors/set-scanner` | **NEW** | `scanner-tuning-section` fields' `:on-commit` (**NEW**, `views/tabs/projectors.clj`, after `:311`) | Yes |
| `:rig/use-show-setup` | yes (`events/handlers/rig.clj:250-256`, routed at `:314`) | the question `handle-request-use-show-setup` opens (`:227-243`), from the rig report's button (`views/dialogs/rig_report.clj:168`) | Yes; `rig-file/use-show-setup` gains `:scanner` |

No new effect: the rig file's write is the existing autosave (`wrap-rig-autosave`, `events/handlers/rig_autosave.clj:34`, on `rig-file/rig-changed?`, `state/rig_file.clj:54`). Tuning runs on each engine thread inside the frame provider (`multi_engine.clj:177-198`); `added` runs where the laser's `laser-frame` delay is first read (an engine thread or the preview, `services/frame_service.clj:464-471`).

## 7. Data examples and invariants

In 01-contract.md: the settings and their ranges (§1), counts at each rate (§2), the rules in order (§3), six frame examples with every output point (§4), the invariants T-1…T-8 (§5), the guard's reserve (§6), the pins (§7) and the saved file (§8). The ones that carry the safety argument:

- **T-1, nothing new lights.** Every lit sample tuning sends is at a point the input lit, or on a lit move of the input; every lit move it sends is a lit move of the input or a stay at a lit point. It holds because every lit line followed by a jump keeps the beam standing, dark, at its end for at least as many points as the colour shift: a shifted colour lands only on those standing points, never on a moving one.
- **The zone still runs last, on the tuned frame.** `guard-safety` wraps the fn tuning runs in (`multi_engine.clj:93-102`), so `apply-safety`'s guarantees hold for what's sent whatever tuning does. A shift after the zone could move a colour onto a point the zone blanked; before it, the zone sees and cuts the shifted frame.
- **With the mirrors' lag matched,** the light lands on the content's own lit path, so a line that starts after a jump no longer lights the jump. A lit line crossing a limit edge inward still spills as far as the mirrors lag, as it does today (H1 Z1 "Overshoot"); tuning neither causes nor fixes that.
- **T-2:** all 0 (or no `:scanner`) returns the same frame and the guard reserves 0: the P0 golden passes unchanged.

## 8. Tests (named test vars + fixtures)

**P0**
- `laser-show.backend.sent-frames-golden-test/sent-frames-as-recorded-test`: 01-contract.md §7's fixtures against `test-resources/sent-frames/golden.edn`.

**P1** (`test/laser_show/animation/scanner_tuning_test.clj`, **NEW**)
- `settings-are-clamped-test`: 01-contract.md §1's table.
- `counts-follow-the-scan-rate-test`: §2's table.
- `nothing-set-returns-the-frame-test`, `dark-frame-returns-the-frame-test`: T-2 and example A, `identical?` over every preset frame and the ILDA fixtures.
- `holds-and-jump-points-test`, `colour-shift-lands-on-the-hold-test`, `corner-hold-scales-with-the-turn-test`, `a-dot-is-drawn-at-the-end-test`, `frame-starting-lit-gets-a-dark-start-test`: §4 examples B–F, every point.
- `added-is-what-tune-adds-test`: T-3 over generated frames (seeded, `SCANNER_FUZZ_SEED`).
- `tuned-frames-stay-on-the-lit-path-property-test`: T-1, generated frames and settings (seeded, `SCANNER_FUZZ_SEEDS`), shrunk with `laser-show.test-support.walk/shrink`.
- `input-points-stay-in-order-test` (T-4), `points-stay-between-their-neighbours-test` (T-5), `added-is-bounded-test` (T-6), `tuning-twice-adds-nothing-test` (T-7, shift 0), `colour-shift-loses-no-light-test` (T-8).

**P2**
- `laser-show.backend.sent-frames-golden-test/untuned-lasers-send-as-recorded-test`: the golden with an empty `:scanner` and with all-0 settings.
- `laser-show.backend.sent-frames-golden-test/tuned-lasers-send-as-recorded-test`: against `tuned-golden.edn`.
- `laser-show.backend.multi-engine-test/safety-runs-after-scanner-tuning-test`: a laser with a blocked area and a large colour shift; every lit move sent is allowed (`safety/intervals` is `[[0 1]]`), beside `safety-runs-after-projector-effects-test` (`test/laser_show/backend/multi_engine_test.clj:530`).
- `laser-show.backend.multi-engine-test/tuning-runs-after-calibration-effects-test`: a Decimate in the chain; the sent frame is `tune` of the decimated one.
- `laser-show.backend.multi-engine-test/failing-tuning-sends-the-untuned-frame-test`: `tune` redefined to throw; the frame is the calibrated one clipped, and `[:scanner-tuning :p]` is reported.
- `laser-show.animation.fit-guard-test/guard-leaves-room-for-tuning-test`: 01-contract.md §6's table. `fit-guard-test/recount-counts-tuning-apart-test`.
- `laser-show.services.frame-service-test/laser-frame-reserves-tunings-points-test`: the reserve is `added` of the composed frame.
- `laser-show.services.offline-render-test/ilda-export-is-tuned-as-sent-test`: beside `ilda-export-is-the-laser-as-it-is-sent-test` (`:68`).
- `laser-show.backend.engine-wire-test/tuned-frame-reaches-the-wire-test`: through the fake DAC (idn-mock-receiver): the decoded samples are the tuned frame quantized and `:duration-us` is its count over the rate.
- The safety tests (`safety_test`, `safety_as_before_test`, the safety tests in `multi_engine_test`) run unchanged.

**P3**
- `laser-show.events.projector-handlers-test/set-scanner-clamps-and-is-undoable-test` (beside `set-fit-clamps-and-is-undoable-test`, `test/laser_show/events/projector_handlers_test.clj:130`).
- `laser-show.state.rig-file-test/report-says-where-tuning-differs-test` and `use-show-setup-brings-tuning-test` (beside `:491`, `:517`).
- `laser-show.state.rig-store-test/round-trip-test` and `laser-show.state.audience-rig-test/rig-file-round-trip-test` pass with a `:scanner` map in their docs.
- `laser-show.services.open-sweep-test` passes with the fixture's `:scanner`.
- `laser-show.ui-test.rig-card-test/scanner-tuning-settings-apply-test` (beside `fit-guard-settings-apply-test`, `test/laser_show/ui_test/rig_card_test.clj:352`): type a µs value, the points label follows, Undo puts it back.
- `laser-show.ui-test.projectors-layout-test`: `#projector-scanner-tuning` is in the left column (`test/laser_show/ui_test/projectors_layout_test.clj:95`).

**P4**
- `laser-show.test-support.galvo-test/tuning-matched-to-the-lag-cuts-stray-light-test`: TEST_30K.ILD and a square at 30 000 pts/s, mirror lag 100 µs: stray light with 01-contract.md §7's tuning is below stray light untuned. Both numbers go in the as-built note; if it doesn't drop, stop and report.
- Contact sheets before and after (AGENTS.md § Frames), with `:sent` and `:galvo` rows, for TEST_30K.ILD, a square, text and a two-shape join, tuning off and on; paths in the as-built note.
- One `output-watch/watch!` run (app-repl skill) of TEST_30K.ILD at 30 000 pts/s, tuning off and on: point counts and the card's fps in the as-built note.

## 9. Out of scope / alternatives considered

- **Jump points in `concatenate-frames`** (F4's suggestion). It runs before calibration, so corner pin changes the lengths it counted; it only sees joins, not the jumps inside text, stars or ILDA files; and its points feed the preview. Tuning sees every jump once, on the laser's final frame.
- **Corner dwell in the generators.** It would miss ILDA files and text and be the same on every laser. Tuning tops up what content already has, so a file authored with dwell isn't doubled (T-7).
- **Dwell at every turn, scaled from 0°** (BEYOND's linear rule). A dense circle would get points at every sample once the corner setting is large. Turns sharper than 45° are the corners the fit guard keeps, so the guard's reserve stays right after it thins.
- **Linear jump points.** Eased points start and stop the mirrors gently; counting a jump's existing moves keeps tuning from adding to an already eased jump (§3 R4).
- **A colour shift that wraps the frame's last colours onto its first points.** That lights the frame's first points with the end's colours, light where the content had none (breaks T-1). The frame instead ends standing at its last point for as many points as the shift.
- **Tuning the test pattern.** `test-pattern-frame` (`multi_engine.clj:115-125`) stays as it is: the calibrate and Identify patterns are for geometry at low power, and the tuning check uses the ILDA test patterns as cues (H25).
- **Decimate's budget.** Decimate thins before tuning (`points.clj:24-31`) and doesn't reserve for it; with both on, the laser draws below Decimate's fps by tuning's points, and the card shows the real count. **Cue warnings** (`routing/compose.clj:231-249`) count content only.
- **Lit-line points** (BEYOND's visible density, extra points along long lit lines), **BEYOND's ShutterDelay** (a mechanical shutter; IDN has no shutter command), **minimum points per frame**, **copying tuning to other lasers**, **starter values per galvo model**: later, each its own plan.
- **The preview** shows frames before calibration (`services/frame_service.clj:454-458`), so it shows no tuning: a shifted colour looks wrong on a screen with no mirrors.
- **Virtual projectors:** none can be made yet (`state/domains.clj:279-282`). projection-geometry (BG-3) P5 composes a zone into its laser's frame before the fit guard, and puts its warps (Lens, Scanner Geometry, Grid Warp) in the calibration chain, so tuning runs after both, with the laser's settings, on the warped frame.
- **Replace or refactor (rule 12):** refactor in place. The guard, recount, routing and `show-frame` each gain one input; the stage is new code.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| core | `scanner-tuning/p0-p2` | `animation/scanner_tuning.clj`, `animation/fit_guard.clj`, `routing/rig.clj` (`:outputs`), `services/frame_service.clj` (`laser-frame`), `backend/multi_engine.clj` (`show-frame`), `backend/output_runtime.clj:200`, P0–P2's tests and goldens | `-n laser-show.animation.scanner-tuning-test`, `fit-guard-test`, `multi-engine-test`, `sent-frames-golden-test`, `offline-render-test`, `engine-wire-test` | — |
| ui | `scanner-tuning/p3` | `events/handlers/projector.clj`, `history.clj`, `views/tabs/projectors.clj`, `load_warning.clj`, `output_runtime/load-of`, `state/rig_file.clj`, `domains.clj` doc, `docs/OUTPUT_DRIVERS.md`, the open-sweep fixture | `projector-handlers-test`, `rig-file-test`, `open-sweep-test`, `rig-card-test`, `projectors-layout-test` | core's P1 commit (it needs `settings`) |
| checks | `scanner-tuning/p4` | `test/laser_show/test_support/galvo.clj`, `contact_sheet.clj`, manual checks, `INSTALL.md`, `README.md` | `galvo-test`, `contact-sheet-test` | core |

`estop-and-blackout` (in progress) edits `backend/multi_engine.clj:50` and `:141`, near but not in `show-frame`: whichever lands second merges master first. projection-geometry (Proposed) edits `test-pattern-frame` (`:115-125`) and the chain's effects, not `show-frame`; the two plans share no function. One integrator merges and runs the gate (the `integrate` skill).
