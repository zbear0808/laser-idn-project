# Consolidation review: status at 60f1626e (2026-12-11)

**Status:** Review (2026-12-11)   **Last verified against:** 60f1626e

Six read-only reviewers re-checked every finding of `00-overview.md` and `01`…`09` against master (brief: `brief-status.md`; reports `status-01`…`status-06`). Read only; no test runs.

## 1. Where it stands

| Area | Done or gone | Still open at HEAD | Waits on |
|---|---|---|---|
| 01 views/CSS (`status-01`) | F3 learn menus; F2c gone with zone maps; F6 partly | ~710 (610 views, 100 CSS) + ~300 dead CSS | tech-debt/01 P2 (dead CSS, F2d), tech-debt/12 P3 (F15), Q11, Q12, new Q-F13 |
| 02 events/state + 09 util (`status-02`) | 02 F1, F3, F6, F9, F10; F7 half; 09 F1/F2 partly | ~265 src, ~10 test | `param-automation/p2` (F2 `chain/core`, F14 `timeline.clj`), Q10 (F11) |
| 03 animation/routing (`status-03`) | F9, F10, F13 mostly, F16 | ~530 src, ~30 test (+~200 formatting; +234 resource/99 test if Q4) | `param-automation/p2`, `zmr-followups/*` (`effects.clj`); F4–F7 need scorecard + contact sheet |
| 04 timeline/vibes/input (`status-04`) | #1 router, #3 setters, #16 | ~195–225 src (+0–150 test) | `param-automation/p2` (#2, #8, #11–#13); tech-debt/08 A (#17); #15 needs scorecard |
| 05 output/tooling + 08 cross-cutting (`status-05`) | 05 F1 (JFR), F2; 08 F1, F4, F10; 05 F10/F11/F13 partly | ~175 src, ~12 Java, ~185 YAML/EDN, ~1,150–2,100 docs/prompts, 1,065 plan lines, 9.1 MB PNG | Q3, Q6–Q9; `zmr-followups/perf` (05 F9) |
| 06/07 tests + dead-code § 12 (`status-06`) | 06 F7, F4 mostly; 07 F1 half, F14 | ~1,700 test (~1,380 without Q1's rest) | Q1, Q13 |

**Total still open:** about **1,900 src** (+ ~300 dead CSS), **1,800 test**, ~185 YAML/EDN, 1–2k doc and prompt lines, ~1,000 plan lines, 9 MB PNG. That is about two-thirds of what the review found; the dead-code track, the shrink review and the two removals took the rest.

**New copies since the review:** ease curves added 3 modulator registrations (03 F2, now 21); Reroute added a 4th `items-vec` block and two chain `case` arms (02 F2) and a 10th `effect_param_ui` arm (01 F4); a 7th settings card, gamepad (01 F5); `switch_pad.clj` has one caller since zone maps went (fold it back); `:test-all` in `deps.edn` equals `:test`; three more interrupted-thread test helpers (07 F4); `step_grid.clj:116` copies `zone_patterns/e-lasers`.

**A gap that's due now:** nothing tests `t/clamp-coord`'s NaN and −0.0 promise since the sample-format pin went (`types.clj:66-71`): the overview's Phase 0 #2, a 3-line test.

**Two small disagreements found:** renaming a track ignores blank text but renaming a take sends `""` (01 F15); `h/current-time-ms` falls back to the clock when an event has no `:time`, a hidden `or` default (09 F8).

## 2. What to do next, in order

1. **Now, no decision, no lane conflict (S each):** the `clamp-coord` test; modulators as one table (03 F2+F3+F12, ~230); `list.clj` senders and helpers (01 F1, ~120); combo/field rows (01 F7+F8, ~125); `settings-card` (01 F5, ~65); `effect_param_ui` pass-through (01 F4, ~60); CSS bases (01 F2a/b/e/f, ~80; delete `css/list.clj:105-121`, not `:130-146`); dead extractors (02 F5, ~40); handler copies (02 F8/F12/F13, ~45); shared text helpers (08 F5, ~30); `deps.edn` and CI (05 F4–F7, ~140 EDN/YAML); small 04 copies (#5, #6, #7, #13, #14, ~45); test tables (06 F1/F2, 07 F2/F8/F10/F4, ~1,100 test).
2. **After `param-automation/p2` and `zmr-followups` land:** 02 F2 `effect_params` into `chain/params` (~80); 03 F8+F1 effect metadata and layout; 04 #8, #11, #12; 02 F14.
3. **60 Hz path, one agent alone on the machine with scorecard and contact sheets:** 03 F5→F6→F7 (~115), F4 generators (~80), 04 #15, 05 F9.
4. **Larger:** 04 #2 recording's double fold, after the spans split (`plans/2026-12-11-shrink-followups.md`).

## 3. Questions for the owner (today's terms)

Moot now: **Q2** (JFR, built as F-6), **Q5** (router, built as D-6), Q1's encode and sample-format half (deleted in `98348200`).

- **Q1. The two frozen "as-before" copies left** (effects, fit guard: test files that keep old code to prove a refactor changed nothing). (a) ★ Keep them until frame-copying phase 6 rewrites those fns; (b) delete now with the `clamp-coord` test (−320 test).
- **Q3. The status bar's Effects time** always reads 0 µs and Base always equals Total. (a) ★ Remove both; (b) measure it for real.
- **Q4. `resources/effect-presets/`:** nothing loads them, and the one-click templates cover them. (a) ★ Delete (−234 resource, −99 test); (b) keep.
- **Q6. The 28 mockup PNGs** (9.1 MB) in `plans/2026-11-21-live-performance-ux/mockups/`, rebuildable from their HTML. (a) ★ Delete; (b) keep.
- **Q7. `prompts/`.** (a) ★ Delete the Bedrock script and the two prompts that contradict the no-comments rule, keep the Calva one if you use it; (b) delete all.
- **Q8. `docs/CLJFX_STATE_MANAGEMENT.md`:** after line 25 it's a generic tutorial whose async examples write state from futures, which the app forbids. (a) ★ Cut to the app's rules, keep the anchor; (b) keep.
- **Q9. PR-only CI** (`ai-code-review.yml`, `pull_request` triggers); the repo uses no PRs. (a) ★ Delete; (b) keep.
- **Q10. Save on a disk with no atomic move** fails, while the rig file and recent files fall back and still write. (a) ★ One writer with the same fallback for all three; (b) keep Save strict.
- **Q11. The hue-shift editor** puts its modulator settings below its strip; rotate and hue put them above. (a) ★ Above everywhere; (b) keep.
- **Q12. The two MTC chips** differ only in their tooltip. (a) ★ One chip, "Following MIDI timecode"; (b) keep both.
- **Q13. `projector_handlers_test.clj:309-325`** passes whether a scan adds or skips a device with no address. (a) ★ Pin "skips it" (today's behaviour); (b) pin "adds it".
- **Q14 (new). `plans/2026-11-19-zones-needs/`** describes zones, which are now removed. (a) ★ Delete the folder; (b) keep.
- **Q15 (new). The compact editors' empty state:** sharing the parameter editor drops the "PARAMETERS" title the effect and cue dialogs show with nothing selected. (a) ★ Accept; (b) keep the title (smaller saving).
- **Q16 (new). OSC "Load defaults"** is a 40-line literal table. (a) ★ Build it from loops (−20); (b) keep the literal list.

Reply all ★, or name the ids you'd change.
