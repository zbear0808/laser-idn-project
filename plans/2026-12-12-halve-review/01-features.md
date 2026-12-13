# Halve review 01: feature inventory

**Status:** Review (2026-12-12)   **Last verified against:** 5ef3d8be
**Depends on:** none   **Supersedes:** none   **Related findings:** consolidation-review Q2–Q4 (`plans/2026-12-07-consolidation-review/00-overview.md:108-110`), shrink-review Q1 (landed: no fragmentation left in `idn/`), protocols plan (`plans/2026-12-09-protocols/00-overview.md`)

Paths are under `src/laser_show/` unless they start with `test/`, `docs/`, `plans/` or `resources/`. Line counts are non-blank lines (the brief's measure); "~" marks an estimate.

## Start here

- **What this is.** Slice 01 of the halve review (`brief.md`): every user-facing subsystem in `src/`, with its src/test/docs lines, its UI entry points, what depends on it, and the K4 list (feature cuts the owner decides). The other slices cite the K4 ids `Q01-n` from §4.
- **The finding in one line.** The ★ answers below save **~9.6k src / ~16.4k test (~26k, 14 % of the repo)**. Halving is only in reach if the owner also takes a *non-★* option on one of two big forks: drop the Shows/timeline stack (Q01-1 b, ~43k alone, ~68k with the other cuts), or keep every tab and cut its depth (every Q01-2…Q01-18 cut, ~50k). With the other slices' K1–K3 (my guess: 25–35k), the first fork goes past half; the second gets to about 80k of the 92k.
- **Next is** the owner's answers in §6; slices 02–07 then drop the cut features' lines from their own plans so nothing is counted twice.
- **Saving by kind (this slice):** K1 ~400 src / ~90 test (F3–F7; DMX's 650 / 750 is counted under Q01-13); K2 none of its own (pointers only); K3 pointers only (F8, for slices 06 and 07); K4 ★ ~9,600 src / ~16,400 test, up to ~29,600 / ~38,300 with every cut.

## 1. How the inventory was counted

- Every tracked `.clj/.cljc/.edn` under `src/`, `resources/`, `test/`, `test-resources/` and every `docs/*.md` was put in **one** feature by the first matching path rule in Appendix A (rules are path fragments, e.g. `timeline/recording|takes|replay|quantize` → *recording*). What matches nothing is *platform* (pipeline, state, subs, show clock, chrome, test harness).
- **Spill-over** (code for a feature inside a shared file such as `subs.clj` or `timeline/model.clj`) was measured by reading every top-level form of every src and test file (a throwaway Clojure reader over `LineNumberingPushbackReader`) and crediting a form to a feature only when its text names that feature's words and no other feature's. `ns` forms and forms naming two or more features stay shared. This is noisy (e.g. "record" also hits the test recording *driver*), so spill-over is quoted only where I checked the top files by hand, and rounded.
- Totals in this run: **src 71,319, test 103,070 (incl. 3,054 `test-resources` edn), docs 2,417**. The brief's 184,425 also has `dev/`, `scripts/`, `.clj-kondo/`, `.agents/` and `deps.edn`.
- Tools run: `clj -M:callgraph dead` (190 rows: 153 test-only, 24 dev-only, 9 none, 4 internal), `grep` for every feature namespace's requirers (§3), `deps.edn:12-34` for libraries.

## 2. The inventory

### 2.1 Lines by feature (direct paths only)

| Feature | src | test | docs | test/src | UI entry points (file:line) |
|---|---:|---:|---:|---:|---|
| Platform (pipeline, state, subs, clock, chrome, harness) | 14,044 | 23,640 | 1,310 | 1.7 | the window (`views/root.clj:65-75`), menus (`views/components/title_bar.clj:60-227`), toolbar, status bar |
| **Shows library + timeline editor** | 8,994 | 9,601 | 0 | 1.1 | Shows tab (`views/root.clj:71`), timeline editor dialog (`views/dialogs/timeline_cue_editor.clj`) |
| Effects, effect chains, visual editors | 6,215 | 4,564 | 0 | 0.7 | Effects tab (`views/root.clj:72`), effect chain editor (`views/dialogs/effect_chain_editor.clj`) |
| Projectors and rig (rig strip, rig file, fit guard, calibration, test pattern) | 4,610 | 9,912 | 0 | 2.2 | Projectors tab (`views/root.clj:73`), rig report after File ▸ Open (`views/dialogs/rig_report.clj`) |
| Cue grid and cue chains (presets, generators, lists) | 4,143 | 4,764 | 0 | 1.1 | Grid tab (`views/root.clj:68`), cue chain editor (`views/dialogs/cue_chain_editor.clj`) |
| Output (driver registry, IDN, LSPS, add-ons, engines) | 4,072 | 8,507 | 505 | 2.1 | Projectors tab's Scan/Add (`views/dialogs/add_projector_manual.clj`), Settings ▸ Add-ons (`views/tabs/settings.clj:82`) |
| **Vibe mode** (Vibes + Perform tabs, show lock, pulses) | 4,018 | 6,818 | 0 | 1.7 | Vibes tab (`views/root.clj:69`), Perform tab (`:70`), show lock switch (`views/tabs/perform.clj:43-52`) |
| Modulators and keyframes | 3,162 | 3,142 | 0 | 1.0 | every numeric param's modulator toggle (`views/components/modulator_param_control.clj`) |
| **Performance recording** (record, takes, replay, quantize) | 2,931 | 8,410 | 107 | **2.9** | Record in the timeline (`views/components/visual_editors/timeline/recording.clj:102`, `header.clj:258`), REC on Perform (`views/tabs/perform.clj:108-118`), Quantize dialog |
| Controller inputs (MIDI, keyboard, triggers, learn) | 2,627 | 5,303 | 0 | 2.0 | Settings ▸ MIDI and Keyboard (`views/tabs/settings.clj:68,72`), a cell's Controls dialog (`views/dialogs/cell_trigger_editor.clj`) |
| Zone groups and targets | 2,157 | 2,516 | 0 | 1.2 | Zone Groups tab (`views/root.clj:74`), Target chip (`views/components/target_control.clj`) |
| **rekordbox import** (+ show sync chips) | 1,959 | 1,773 | 0 | 0.9 | File ▸ Import from rekordbox… (`views/components/title_bar.clj:95-98`) |
| Zone patterns and pattern pads | 1,753 | 1,822 | 0 | 1.0 | Pattern/Reroute chips (`views/components/zone_pattern_editor.clj`), Grid tab's pad strip (`views/components/pattern_pads.clj`) |
| Step grid | 1,171 | 1,651 | 0 | 1.4 | STEP pad / Steps style (`views/components/zone_pattern_editor.clj:311,324,469`) |
| **CDJ network (Pro DJ Link)** (+ simulator) | 1,152 | 1,207 | 0 | 1.0 | Settings ▸ CDJ network (`views/tabs/settings.clj:58`, `views/components/djlink_settings.clj:130`) |
| ILDA files (import as clips, `.ild` export) | 1,136 | 1,074 | 380 | 0.9 | preset bank's ILDA tab (`views/components/preset_bank.clj:46,53`), a cell's Export .ild (`views/components/grid_cell.clj:283`) |
| Timecode (MTC, LTC, hub) | 1,008 | 752 | 0 | 0.7 | Settings ▸ Timecode (`views/tabs/settings.clj:60`), a show's TC sync chip |
| Safety zones (**safety stage**) | 1,001 | 1,531 | 0 | 1.5 | the projector panel's safety editor (`views/components/safety_editor.clj`) |
| Undo/redo | 994 | 1,788 | 0 | 1.8 | Edit ▸ Undo/Redo (`views/components/title_bar.clj:106-128`) |
| Preview (+ rasterizer) | 759 | 889 | 0 | 1.2 | the preview split (`views/root.clj:104-123`), View ▸ Show Preview (`title_bar.clj:172`) |
| Parameter automation | 646 | 707 | 0 | 1.1 | automation lanes in the timeline header (`views/components/visual_editors/timeline/header.clj:125`) |
| DMX in (Art-Net, sACN codecs) | 611 | 733 | 63 | 1.2 | **none** (no src caller: §3) |
| Ableton Link | 604 | 661 | 0 | 1.1 | Settings ▸ Link (`views/tabs/settings.clj:54`), toolbar Link status |
| OSC input | 392 | 133 | 0 | 0.3 | Settings ▸ OSC (`views/tabs/settings.clj:70`) |
| Text cues (Hershey font) | 313 | 139 | 0 | 0.4 | the Text preset (`animation/presets.clj:122`) |
| Profiling (frame profiler, JFR) | 255 | 45 | 52 | 0.2 | status bar's frame times (dev mode) |
| MIDI Clock and MMC | 217 | 149 | 0 | 0.7 | Settings ▸ MIDI Clock (`views/tabs/settings.clj:56`) |
| Gamepad | 201 | 213 | 0 | 1.1 | Settings ▸ Gamepad (`views/tabs/settings.clj:74`) |
| Clipboard | 174 | 626 | 0 | **3.6** | Edit ▸ Copy/Paste/Clear (`title_bar.clj:131-144`) |

The four bold rows plus timecode and automation are the **Shows/timeline stack**: 16,690 src and 22,450 test directly, plus spill-over (§2.2).

### 2.2 Spill-over checked by hand (feature code inside shared files)

| Feature | Biggest shared-file shares (src) | ≈ src | ≈ test |
|---|---|---:|---:|
| Recording | `timeline/model.clj` 468, `…/timeline/header.clj` 240, `events/handlers/timeline.clj` 153, `timeline_editor.clj` 95, `…/timeline/toolbar.clj` 86, `…/timeline/draw.clj` 80, `events/core.clj` 62, `events/handlers/menu.clj` 50 | 1,400 | 1,700 (`timeline/model_test` 536, `ui_test/timeline_editor_test` 332, `events/timeline_handlers_test` 278) |
| Vibe mode | `subs.clj` 448, `views/components/grid_cell.clj` 131, `events/handlers/input.clj` 77, `events/handlers/triggers.clj` 43 | 900 | 1,800 (`subs_test` 662, `services/show_clock_test` 296, `events/handlers/input_test` 283) |
| Timecode | `timeline/shows.clj` 81, `subs.clj` 84, `views/tabs/shows.clj` 58, `input/devices.clj` 43, `events/handlers/timeline.clj` 41 | 600 | 2,300 (`events/shows_handlers_test` 523, `animation/show_time_test` 270, `services/show_clock_test` 246) |
| Zone patterns | `subs.clj` 91, `services/frame_service.clj` 34, `animation/show_time.clj` 14 | 700 | 1,400 |
| Automation | `events/handlers/timeline.clj` 77, `timeline/model.clj` 56, `timeline/layout.clj` 56, `…/header.clj` 43 | 430 | 770 |
| Link + MIDI Clock | `views/toolbar.clj` 82, `events/handlers/timing.clj` 68 + 25 | 390 | 540 |
| OSC | `events/handlers/input.clj` 74, `views/components/identify_input.clj` 53 | 250 | 980 (`input/devices_test` 262, `events/handlers/input_test` 184, `state/controller_setup_test` 151) |
| CDJ + rekordbox | `subs.clj` 64 + 19, `app.clj` 48, `timeline/playback.clj` 49 | 360 | 255 |

### 2.3 What depends on what (requirers, grep of `src/`)

| Feature | Required by (outside its own files) | Library it brings (`deps.edn`) |
|---|---|---|
| `input.osc` | `input/devices.clj`, `events/handlers/input.clj` | `overtone/osc-clj` (`deps.edn:19`) |
| `input.gamepad` | `app.clj:41,251` only | Jamepad, native (`deps.edn:31`) |
| `input.link` | `state/domains.clj`, `app.clj`, `events/core.clj`, `events/handlers/timing.clj` | beat-carabiner + timbre (`deps.edn:23-26`); beat-link and crate-digger come with it, so cutting Link alone drops no jar while the CDJ code stays |
| `input.midi-clock`, `input.mtc` | `input/midi.clj`, `services/show_clock.clj` | (midi-clj) |
| `input.ltc`, `input.timecode-hub` | `input/devices.clj`, `services/show_clock.clj`, `events/handlers/timecode.clj`; hub also by `dmx/artnet.clj` | none |
| `input.djlink`, `djlink.decks` | `app.clj`, `events/core.clj`, `state/domains.clj`, `events/handlers/djlink.clj`, `services/show_clock.clj`, `timeline/playback.clj`, `subs.clj` | beat-link (via beat-carabiner) |
| `input.djlink-sim` | `state/domains.clj`, `events/handlers/djlink.clj`, `views/components/djlink_settings.clj` (and `dev/user.clj`, three tests) | none |
| `rekordbox.*` | `events/core.clj`, `events/handlers/djlink.clj`, `events/handlers/rekordbox_import.clj`, `subs.clj` | crate-digger (via beat-link) |
| `timeline.recording` | `animation/show_time.clj`, `services/show_clock.clj`, `services/offline_render.clj`, `events/core.clj`, `views/tabs/perform.clj`, three timeline views | none |
| `timeline.takes` | 16 namespaces incl. `routing/targets.clj`, `timeline/model.clj`, `services/frame_service.clj` | none |
| `timeline.automation` | `events/handlers/chain/core.clj`, `timeline/model.clj`, `subs.clj`, six timeline views | none |
| `routing.step-grid` | `events/handlers/step_grid.clj`, `views/components/zone_pattern_editor.clj`, `views/components/step_grid.clj`, `subs.clj` | none |
| `routing.zone-patterns` | 17 namespaces incl. `vibes/library.clj`, `vibes/reactions.clj`, `services/show_clock.clj`, `services/frame_service.clj` | none |
| `vibes.*` | 20 namespaces incl. `timeline/replay.clj`, `events/handlers/recording.clj`, `services/show_clock.clj`, `state/history.clj` | none |
| `animation.text` | `animation/presets.clj`, `events/handlers/chain/params.clj`, `views/components/parameter_controls.clj` | none |
| `services.offline-render` | `events/core.clj`, `events/handlers/ilda.clj`, `backend/multi_engine.clj`; **and the frame contact sheet** (`test/laser_show/test_support/contact_sheet.clj`), which AGENTS.md § Testing requires | none |
| `services.rasterizer` | **nothing in src** (callgraph: test-only, `services/rasterizer.clj:29,101,114`) | none |
| `dmx.*` | **nothing in src** (callgraph: all 60+ vars test-only, `dmx/artnet.clj:27-136`, `dmx/merge.clj:47-177`, `dmx/sacn.clj:30-…`) | none |
| `output.addons`, `output.lsps` | `app.clj`, `events/core.clj`; `output/driver.clj` | none |

Two dependency facts matter for the questions: **recording records the vibe pads** (`timeline/recording.clj` ns doc; `events/handlers/recording.clj` requires `vibes.faders`), so cutting vibe mode means cutting or rewriting recording; and **the vibe library names zone patterns** (`vibes/library.clj` requires `routing.zone-patterns`), so cutting zone patterns touches vibes.

## 3. Findings outside K4 (for the slices that own them)

| # | Finding (file:line) | Kind | Saving src / test | Severity | Owner slice |
|---|---|---|---|---|---|
| F1 | DMX codecs have no caller in src: every `dmx/*` var is test-only (`clj -M:callgraph dead`), and so are the hub's Art-Net entries (`input/timecode_hub.clj:106-162`). They are P3a-1…3 of the protocols plan, landed today (5ef3d8be); the node that would call them isn't built. | K1 or keep (Q01-13) | 650 / 750 / 63 docs | Med | 05, 07 |
| F2 | `services/rasterizer.clj` (118) has no src caller; only the contact sheet and tests draw with it. Moving it to `test/laser_show/test_support/` saves no line but takes it out of src. | K1 (move) | 0 (−118 src, +118 test) | Low | 05 |
| F3 | `resources/effect-presets/` (9 files, ~100 lines) are still loaded by nothing in src, only `test/laser_show/animation/effect_presets_test.clj` (87). Consolidation Q4 is **still open**. | K1 | ~100 res / 87 | Low | 04, 07 |
| F4 | JFR's REPL recording and spike detection (`profiling/jfr_profiler.clj:34-130`) have no src caller; only `emit-frame-event!` (`:158`) is used, from `services/show_clock.clj:108`. Consolidation Q2 is **still open**. | K1 | ~120–240 | Low | 05 |
| F5 | The status bar's "Effects" time (`views/status_bar.clj:114`) still always reads 0: `services/show_clock.clj:108` passes `:effects-time-us 0`. Consolidation Q3 is **still open**. | K1 | ~10 | Low | 02 |
| F6 | `input/djlink_sim.clj` (188) is dev-only: callgraph marks 22 of its vars dev-only, test-only or none (`:39,153,156,190,214` have no caller at all). It is reached from the Settings card (`views/components/djlink_settings.clj`) and `state/domains.clj`. | K1 (trim the 5 uncalled) or goes with Q01-5 | ~30 / 0 | Low | 05 |
| F7 | `state/extractors.clj:71-83` (`projectors`, `projectors-items`, `streaming-data`) have no caller. | K1 | ~14 | Low | 03 |
| F8 | Test/src outliers a K3 should look at first: show lock 150 src / **901** test (6.0×, `test/laser_show/events/show_lock_test.clj` 873); clipboard 3.6×; recording 2.9×; rig 2.2×; output 2.1×; controller inputs 2.0×. | K3 | (slices 06, 07) | Med | 06, 07 |
| F9 | Four Help-menu items are developer tools a user never needs: IDN Stream Logging, Zone Routing Debug, Reload Styles/App Code, Save State Debug (`views/components/title_bar.clj:203-227`). Reload and Save State Debug are dev-mode only; the two toggles are not. | K4-small (Q01-18) | ~60 / ~110 (`events/save_state_debug_test.clj` 54, part of `menu_system_handlers_test`) | Low | 02, 03 |

## 4. The K4 list (feature cuts: the owner decides)

Each entry: what goes (src / test / docs, direct + checked spill-over, rounded), what a user loses on stage, what depends on it. Questions are in §6 in rule-13 form.

| Id | Cut | ≈ src | ≈ test | docs | Lost on stage | Blocks / entangled with |
|---|---|---:|---:|---:|---|---|
| Q01-1 b | **The whole Shows/timeline stack** (Shows tab, timeline editor, recording, automation, timecode, CDJ, rekordbox) | 17,700 | 25,000 | 107 | pre-programmed shows that play with a track; every sync to a DJ's set | everything below in this group; `offline_render` stays for the contact sheet |
| Q01-1 c | **Vibe mode** (Vibes + Perform tabs) *and* recording, which records it | 9,300 | 18,500 | 107 | the five-button mode (HIT, ACCENT, FLASH, VIBE, BLACKOUT) and REC | `vibes/library.clj` ↔ zone patterns; the Grid stays |
| Q01-2 | Performance recording (record, takes, replay, quantize) | 4,400 | 10,100 | 107 | recording a live set into a show, takes, comping, quantize | needs Q01-3 thought: recorded faders are automation lanes |
| Q01-3 | Parameter automation (envelopes on clips and tracks) | 1,100 | 1,500 | 0 | drawn parameter curves in a show | `events/handlers/chain/core.clj`, `animation/param_curves.clj` |
| Q01-4 | Timecode (MTC, LTC, hub, a show's TC sync) | 1,600 | 3,000 | 0 | shows chasing a DAW's or console's SMPTE | rekordbox's timecode slots (`rekordbox/timecode.clj`) lose their use |
| Q01-5 | CDJ network + the rekordbox *stick* readers (keep the XML import) | 1,800 | 1,800 | 0 | shows following a CDJ deck; importing straight from a USB stick | beat-link stays while Link stays; `djlink_sim` goes with it |
| Q01-6 | MIDI Clock/MMC (keep Link) | 290 | 290 | 0 | tempo and transport from a DAW over MIDI | `input/midi.clj`, `services/show_clock.clj` |
| Q01-7 | Gamepad | 220 | 290 | 0 | an Xbox pad as a trigger surface | Jamepad's native libraries leave the jar |
| Q01-8 | OSC input | 640 | 1,100 | 0 | TouchOSC and other OSC controllers | protocols P1 OSC feedback would never start |
| Q01-9 | Step grid (keep the other zone-pattern styles) | 1,200 | 1,800 | 0 | the per-step zone sequencer window | `views/components/zone_pattern_editor.clj:311-469` |
| Q01-10 | Zone patterns + pattern pads + step grid | 3,700 | 5,000 | 0 | chases and alternations across zones; the pad strip | `vibes/library.clj`, `vibes/reactions.clj` change |
| Q01-11 | Keyframe modulators (keep the LFO-style ones) | 1,200 | 900 | 0 | exact parameter shapes over a period | `animation/modulation.clj`, clipboard, rig file |
| Q01-12 | Canvas visual editors → the existing sliders (`views/components/parameter_controls.clj`) | 2,200 | 1,000 | 0 | dragging points, the curve editor, the hue wheels | `canvas_interaction.clj` stays: the timeline and safety editor use it |
| Q01-13 | DMX in, parked until its node is built (F1) | 650 | 750 | 63 | nothing today | protocols P3a-4…9, P3b, P3c, P4 |
| Q01-14 | Add-on drivers + LSPS (IDN only; keep the registry) | 900 | 1,700 | ~300 | non-IDN DACs (they ship as add-on jars, protocols `Q-PR-5`) | `plans/2026-11-24-plugins/`; `laser-show.output.api` is an outside API (planning guide tier 2) |
| Q01-15 | The rig as its own file → saved in the show | ~900 net | ~1,300 net | 0 | the rig staying put when another show opens; the rig report | D-30 (`state/rig_file.clj` ns doc); `events/handlers/rig_autosave.clj` |
| Q01-16 | Vibe extras: tap reactions, auto-advance, the two faders (keep the watchdog) | 600 | 700 | 0 | effects that move with presses; auto vibe rotation; Intensity/Morph | `vibes/library.clj`, `services/frame_service.clj` |
| Q01-17 | Text cues | 310 | 140 | 0 | laser text | `animation/presets.clj:122` |
| Q01-18 | Developer menu items and the JFR REPL layer (F4, F5, F9) | 250 | 110 | 0 | nothing on stage | consolidation Q2, Q3 |
| Q01-19 | Freeze the protocols plan's open phases (P1 feedback, P3a-4+, P3b, P3c, P4 GDTF, P5b NDI, P5c CITP) | 0 now | 0 now | 0 | features not built yet | `plans/2026-12-09-protocols/00-overview.md` |
| — | **Not cuttable here:** the safety stage (`animation/safety.clj`, `idn/frame_rules.clj`, `events/safety_guard.clj`, their tests and the as-before pins `test/laser_show/animation/safety_as_before*.clj` 616, `test/laser_show/idn/frame_rules_as_before_test.clj` 163): owner question in slice 07 only. The show lock (planning guide tier 2 lists it as safety), the fit guard and the test pattern's clamp: kept. IDN, Hello and the reference tests: outside oracles. | | | | | |

Overlaps: the spill-over columns overlap a little where a form names two cut features (it was left shared, so the sums undercount rather than double count), but Q01-1 b contains Q01-2…Q01-5, and Q01-10 contains Q01-9. Treat each sum as ±20 %.

## 5. What the answers add up to

| Package | src | test | Share of 184k | Tabs left |
|---|---:|---:|---:|---|
| ★ answers (Q01-2, -3, -5, -7, -9, -13, -18 cut; rest kept) | ~9,600 | ~16,400 | ~14 % | all eight |
| "Keep every tab, cut the depth": every Q01-2…Q01-18 cut (Q01-10 instead of -9) | ~20,800 | ~29,700 | ~27 % | all eight, thinner |
| "Live first": Q01-1 b + Q01-6…-18 (Q01-10 instead of -9) | ~29,600 | ~38,300 | ~37 % | Grid, Vibes, Perform, Effects, Projectors, Zone Groups, Settings |
| Only the protocol and device cuts (Q01-6, -7, -8, -13, -14) | ~2,700 | ~4,100 | ~4 % | all |

Half (−92k) needs the "Live first" row plus the other slices' K1–K3, or the middle row plus more K1–K3 than I expect from them. My ★ answers on merit don't get there: if the owner wants half, Q01-1 is the decision that matters, and the rest are details.

## 6. Questions for the owner

- **Q01-1. Which of the three ways to play does the app keep?** Today it has three: the Grid (press cues live), vibe mode (five big buttons that pick cues for you, on the Vibes and Perform tabs), and Shows (a show programmed on a timeline that plays with a track, following timecode or a CDJ). (a) ★ Keep all three and cut inside them (Q01-2…Q01-18): each serves a different gig, and the depth is where the test weight is. (b) Drop Shows and everything that syncs it: −17.7k src, −25k test; the app becomes a live instrument only. (c) Drop vibe mode and recording: −9.3k src, −18.5k test; the Grid and Shows stay. Blocks: every other question's numbers.
- **Q01-2. Performance recording.** Pressing REC records what you play on the pads into a show, as takes you can comp and quantize. (a) ★ Cut it (−4.4k src, −10.1k test): it has the heaviest tests per line in the app (2.9×), and shows can still be built by hand. (b) Keep it. (c) Keep recording, cut takes and comping (~−1.5k src; one pass per track).
- **Q01-3. Parameter automation.** Curves you draw (or record) that move an effect's parameter through a show. (a) ★ Cut it with Q01-2 (−1.1k, −1.5k): recorded faders are its main source, and keyframe modulators (Q01-11) still shape a parameter. (b) Keep it.
- **Q01-4. Timecode.** A show can follow SMPTE from a DAW or console (MIDI timecode, or LTC from an audio input, built today). (a) ★ Keep it: it is the one sync that works with any gear. (b) Cut it (−1.6k, −3.0k).
- **Q01-5. The CDJ network and the stick readers.** The app joins a Pioneer DJ network to follow a deck, and reads a rekordbox USB stick. (a) ★ Cut both, keep the rekordbox XML import (−1.8k, −1.8k): timecode covers the sync, XML covers the set list. (b) Keep both. (c) Keep the CDJ network, cut timecode instead (Q01-4 b).
- **Q01-6. MIDI Clock and MMC.** Tempo and play/stop from a DAW over MIDI. (a) ★ Keep (−290 only; common in live rigs). (b) Cut.
- **Q01-7. Gamepad.** An Xbox controller as a trigger surface. (a) ★ Cut (−220, −290, and a native library): MIDI covers hardware triggers. (b) Keep.
- **Q01-8. OSC input.** TouchOSC and similar. (a) ★ Keep: protocols P1 builds on it. (b) Cut (−640, −1.1k).
- **Q01-9. The step grid.** The window that sequences zones step by step (a zone pattern's Steps style). (a) ★ Cut it, keep the other pattern styles (−1.2k, −1.8k). (b) Keep. (c) Cut all zone patterns and the pad strip (Q01-10: −3.7k, −5.0k; vibes need changes).
- **Q01-10.** see Q01-9 (c).
- **Q01-11. Keyframe modulators.** A parameter that moves through set values over a period, besides the wave modulators. (a) ★ Keep if Q01-3 is cut (it's then the only exact shape). (b) Cut (−1.2k, −0.9k).
- **Q01-12. The drawing editors.** The curve, hue, 2-D, rotate and scale canvases in the effect editors. (a) ★ Keep: they are the effect editors' main feel, and their tests are light (0.5×); slice 02 shrinks them by merging shells. (b) Replace them with the sliders that already exist (−2.2k, −1.0k).
- **Q01-13. DMX in.** Art-Net and sACN decoding landed today, but nothing calls it yet. (a) ★ Park it: delete now, restore from git when the node is built (−650, −750, −63 docs). (b) Keep it and wire it (adds code). You ruled on its spec readings today, so (b) may be what you want.
- **Q01-14. Add-on drivers and LSPS.** Non-IDN DACs are add-on jars through LSPS and the add-on API. (a) ★ Keep: the plugins plan and `Q-PR-5` depend on it. (b) IDN only (−0.9k, −1.7k, −~300 docs).
- **Q01-15. The rig file.** Projectors, safety zones and calibration live in a file of their own, so the rig stays when another show opens. (a) ★ Keep (your D-30). (b) Save the rig in the show (~−0.9k, −1.3k net; the rig report goes).
- **Q01-16. Vibe extras.** Tap reactions, auto-advance, Intensity and Morph faders. (a) ★ Keep (small, and they are what makes vibe mode play itself). (b) Cut (−600, −700; the watchdog stays).
- **Q01-17. Text cues.** (a) ★ Keep (−310 only). (b) Cut.
- **Q01-18. Developer menu items and the JFR REPL layer.** IDN Stream Logging and Zone Routing Debug in Help for everyone; JFR start/dump/spike functions with no caller; the status bar's always-zero Effects time. (a) ★ Cut them, keeping the JFR frame event (−250, −110; also answers consolidation Q2 a and Q3 a). (b) Keep.
- **Q01-19. The protocols plan's open phases.** P1 feedback, the rest of P3a, P3b, P3c, GDTF, NDI and CITP would each add code while this review tries to halve it. (a) ★ Freeze them until the halving lands, then decide each again. (b) Carry on in parallel.

Reply all ★, or name the ids you'd change.

## 7. Order and dependencies on other slices

1. Q01-1 first: it decides whether slices 02, 04, 06 and 07 count the timeline's views, model and tests at all.
2. After the answers, each slice removes the cut features' files (Appendix A's rules say which) from its own estimate. Slice 06 owns the K3 of the show-lock and clipboard tests (F8); slice 07 the recording and output ones.
3. A cut feature is deleted whole in one phase per feature (planning-guide rule 12: callers above, its tests go with it). Recording before automation (automation reads takes); CDJ before rekordbox's stick readers; Q01-10 touches `vibes/library.clj`, so it lands before any vibes refactor in slice 04.
4. Cuts that touch saved files (show, rig, `[:config :input :trigger-map]`) are tier 2: no migration (AGENTS.md § No Users Yet), but `state/persistent_test.clj` and `services/open_sweep_test.clj` fixtures change in the same commit.
5. Nothing here moves the safety stage. Q01-1 b, Q01-2 and Q01-10 touch `services/show_clock.clj` and `services/frame_service.clj` (60 Hz): deleting a branch is safe, but the integrator runs the scorecard and a contact sheet before and after (*needs evidence*).

## Appendix A. Path rules (first match wins; tested against the path)

```
safety      animation/safety|idn/frame_rules|events/safety_guard|safety_editor|safety_as_before|frame_rules_as_before|safety_test|safety_guard
dmx         (^|/)dmx/|DMX_ARTNET
ilda        ilda|offline_render|ILDA_IDTF
text        animation/text|/fonts/
rekordbox   rekordbox|show_sync
djlink      djlink|cdj_follow|shows_cdj
timecode    input/ltc|input/mtc|timecode_hub|handlers/timecode|timecode_settings|timeline/timecode|ltc_property|test_support/ltc|timecode_handlers
link        input/link|link_settings|timing_handlers_link
midiclock   midi_clock
gamepad     gamepad
osc         osc
profiling   profiling|jfr|PROFILING
recording   timeline/recording|timeline/takes|timeline/replay|handlers/recording|quantize|recorded|takes|pre_takes|show_clock_replay|replay|recording_|RECORDED_SHOWS|timeline_record
automation  automation|param_curves|param_readout
vibes       vibes/|handlers/vibes|vibe_|tabs/vibes|tabs/perform|css/vibes|slider_meters|show_lock|animation/pulses|perform_test|vibes_test|vibes_desc|vibe_starter
stepgrid    step_grid
zonepat     zone_pattern|pattern_pads|switch_pad|zone_remap|pad_timing|zone_effects
shows       timeline/|handlers/shows|handlers/timeline|tabs/shows|show_table|now_playing|css/shows|css/timeline|visual_editors/timeline|timeline_|shows_|show_editor|editor_defaults
rig         routing/rig|state/rig_|handlers/rig|rig_strip|rig_card|rig_report|rig_file_status|tabs/projectors|add_projector|load_warning|fit_guard|test_pattern|calibration|group_matrix|handlers/projector|projector_|projectors_|transform_advanced|test_support/rigs|rig_shows|scale_test|scale_timing|rig_handlers|rig_autosave|rig_load|rig_store
zones       routing/|zone_|tabs/zones|css/zones|target_control|zones_
output      output/|idn/|backend/|handlers/addons|handlers/connection|handlers/output_sync|addon_settings|driver_fields|streaming_status|discovery_drivers|output_sync|engines\.clj|fake_dac|idn_datagrams|OUTPUT_DRIVERS|output_watch|encoder_wire|addons_
modulators  modulat|keyframe
effects     animation/effects|effect_|tabs/effects|visual_editors/|handlers/effects|handlers/chain|chain_params|chain_helpers|css/visual_editors|effects_|item_effects|color_picker|compact_editors|canvas_interaction|published_effects|transform_clamp|chain_editor|registr|animation/colors|calibration_editor
grid        cue_chain|tabs/grid|grid_|handlers/grid|presets|generators|preset_|css/grid_cells|chains|item_tree|views/components/list|css/list|list_|cue_timing|cue_load|interpolation|frames|handlers/list
history     history
clipboard   clipboard
inputs      input/|handlers/input|input_mapper|triggers|trigger_|cell_trigger|keyboard|midi|identify_input|key_triggers|learn|keys|key_filter|tap_tempo|shuffle_bag
preview     preview|rasterizer|clock_view|frame_concatenation|contact_sheet
platform    everything else
```

## Verification (2026-12-12)

- `verify-a.md`: the per-feature table reproduces (71,319 / 103,070). Q01-1 b src confirmed, test overstated ~300 (`output/recording_driver`, `rig_shows_test` misfiled). Q01-2 test overstated: the replay golden (2,236) is also 07 K2-1's. Vibe mode by file confirmed, net ~3.4–4.5k src (`animation/pulses.clj` stays; the show lock is in the vibe row). Q01-10 by file 2,924 / 3,473; spill-over unverified.
- `verify-b.md`: DMX test-only confirmed; the Art-Net TC source is not: `artnet-decoder` is called per tick (`services/show_clock.clj:252`).
