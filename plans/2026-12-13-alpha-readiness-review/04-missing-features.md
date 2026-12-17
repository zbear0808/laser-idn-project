# 04 · Missing features (alpha-readiness review)

Reviewer: missing-features lens. Worktree `alpha-readiness`, base `ae55a75c`. Read-only; nothing run but `grep`/`git log` and a short web search for competitor feature lists (Pangolin compare page, LaserOS academy, ILD Render hardware wiki, laser.cx IDN page).

## 1. Summary

Feature-wise the app is broad, wider than most hobby tools: a cue grid, an effects grid, zones and zone patterns, a timeline with MTC/LTC/CDJ sync, vibe mode, MIDI/OSC/gamepad/Link/MIDI clock, ILDA import and export, text, per-projector safety zones, calibration, a preview and multi-projector output. What's missing is mostly at the two ends of the core loop, *connect a projector* and *stop it*. **What limits the alpha, from this lens: almost no stranger can connect their laser.** Only IDN and the app's own LSPS are built in, and IDN-native DACs are rare (DexLogic StageMate, or a Helios through an OpenIDN adapter). Ether Dream, Helios USB, LaserCube, Pangolin FB3/FB4 and EasyLase all need add-on jars that live in other repos, and nothing links to them. Next come a Stop/BLACKOUT that really stays dark (planned, not built), no recovery file for the project, and raw output with no point optimisation, so the first frames on a real galvo look worse than in other software.

## 2. Findings

### F1 · Hardware support: only IDN and LSPS, and no add-on is published or linked (alpha-blocker)
- **Where:** README.md:108-114; docs/OUTPUT_DRIVERS.md:8-12; `src/laser_show/output/` (driver.clj, lsps.clj, addons.clj). `grep -ri "helios|etherdream|lasercube" src README.md docs/OUTPUT_DRIVERS.md` finds nothing. Plans name `laser-show-pangolin-addon` and `laser-show-ildawave-addon` as add-ons in other repos (plans/2026-12-09-protocols/00-overview.md, Q-PR-1), and `Q-PR-5` keeps hardware ILDA DACs as add-ons.
- **What's wrong:** the core loop starts with "connect a projector". The common hobby and prosumer DACs don't speak IDN (ILD Render's hardware list names only StageMate and IDN Toolbox under IDN; laser.cx: Helios needs the OpenIDN adapter). Competitors (QuickShow and Beyond with FB3/FB4, LaserOS with LaserCube, ILD Render and Modulaser with Ether Dream, Helios and LaserCube) work with that hardware out of the box.
- **Why it matters:** most strangers who download the alpha can't light anything. They see a Scan that finds nothing and an LSPS option that asks them to write a bridge in Python.
- **Fix:** before alpha, publish and link at least the Helios (open SDK, USB, the cheapest common DAC) and Ether Dream drivers, as add-on jars on the releases page or bundled. Add a "Supported hardware" table to the README (built in, add-on, through an adapter) and a line in the Scan's empty state that points to it. Decide now what the add-on API promises outsiders. docs/OUTPUT_DRIVERS.md:12 says "no version number… a change in what a call means is not caught at load". That is fine with no users, but it becomes a silent breakage once strangers write drivers. **M–L.**
- **Severity:** alpha-blocker. *Read, plus grep (Ran).*

### F2 · A Stop/BLACKOUT that stays dark, on every tab, is unbuilt (alpha-blocker)
- **Where:** `events/handlers/timing.clj:63-72`: `handle-transport-stop` only sets `[:playback :playing?]` false and requests a restart. It doesn't touch the test pattern or identify, and held cues stay held. BLACKOUT exists only in the vibe layer (Perform). Escape is Stop (`views/components/title_bar.clj:146`, `keyboard_settings.clj:57`). The plan is plans/2026-12-03-dark-means-dark/00-plan.md@5ad5a88d: **Ready**, owner answered all ★ on 2026-12-12, and no `dark-means-dark/p*` commit is on master (`git log`).
- **What's wrong:** every laser tool has an e-stop or blackout that holds. Here the next grid click, key or pad brings back every held cue at once (LV-1, Critical); a test pattern survives Stop (RS-4); and a timecode or CDJ show can take over during a stop (decision 4, R11).
- **Why it matters:** "light going somewhere, or at some time, the operator didn't ask for" is in the brief's blocker class. Strangers will treat Esc or ■ as the panic button.
- **Fix:** build dark-means-dark P1–P3 (its P4 wording can be a known issue). **M.**
- **Severity:** alpha-blocker. *Read.*

### F3 · No recovery file for the project (alpha-blocker)
- **Where:** the rig autosaves with a `.bak` (`state/rig_store.clj:82-97`, `events/handlers/rig_autosave.clj`). The project (cues, effect cells, shows, timelines, vibes, bindings) is written only by File → Save. `grep -i "recovery|autosave" state/persistent.clj events/handlers/menu.clj app.clj` finds only the rig's. Reopening the last project now works (`app.clj:140-166`, `startup-show`), so that part of ux-review feature #6 is fixed. Its recovery-file part is still open.
- **What's wrong:** a crash, a JVM kill or a power cut during programming loses everything since the last Save. Beyond and QuickShow keep auto-backups.
- **Why it matters:** "lost work" is a blocker class. An alpha is when crashes are likeliest.
- **Fix:** write a recovery zip off the event thread, through the existing save path, about every 60 s while the project is dirty and on each Stream on. Offer it on start when it's newer than the saved file. **S–M.**
- **Severity:** alpha-blocker. *Read, plus grep (Ran).*

### F4 · No point optimisation or scanner tuning for real galvos (alpha-should)
- **Where:** `animation/frames.clj:8-22`: a join between frames adds just one blank point at the source and one at the target. Generators spread points evenly along segments with no corner dwell (`animation/generators.clj:110-120`, the square). Calibration offers only `:rgb-curves`, `:axis-transform`, corner pin and decimate (`animation/effects/calibration.clj:54`, `:78`), with no colour or blanking shift (delay) and no blank-jump interpolation tuned to the scan rate.
- **What's wrong:** on a real projector this gives rounded corners, tails and streaks where the beam turns on before the galvos land, and colours offset from the geometry. Beyond and QuickShow ship per-projector scanner tuning (colour shift, blanking shift, dwell), and ILDA files are usually authored with that dwell expected.
- **Why it matters:** the alpha's first impression on real hardware is a worse-looking picture than free tools give. (The safety zone still clips, so this is about quality, not safety.)
- **Fix:** add a per-projector "Scanner tuning" calibration effect (colour shift in samples, and blank and corner dwell counts, scaled by scan rate). Also add blank interpolation on long jumps in `concatenate-frames`, at a count based on jump distance. Keep it out of the safety-stage files. Check it with contact sheets and the fake DAC. **M.**
- **Severity:** alpha-should. *Read.*

### F5 · Editing goes live: no off-air preview or audition (alpha-should)
- **Where:** plans/2026-12-03-audition/00-plan.md@5257d6b5 is **Proposed**, and its "Start here" says nothing is built. Opening a cell plays it, and editors draw only on air (BL-2/3/4, FR-7).
- **Why it matters:** the workaround (Stream off while programming) works, and the known-issues note must say it.
- **Fix:** audition P1 (opening never plays) before alpha; the rest later. **M.**
- **Severity:** alpha-should. *Read.*

### F6 · No sign whether a laser actually receives (alpha-should)
- **Where:** plans/2026-12-03-honest-status/00-plan.md decision 10 (Proposed): tiles say "Sent" for good, and IDN-RT acknowledge is a later Tier 2 plan. Manual add (`views/dialogs/add_projector_manual.clj`) doesn't check that the address answers.
- **Why it matters:** a stranger on the wrong subnet or interface sees "streaming" and dark lasers, and can't tell why. It's the most likely first support question.
- **Fix:** at least a Hello ping after Add Manual and on each Stream on ("No answer from 192.168.1.50"), and list the interface the scan used. **S–M.**
- **Severity:** alpha-should. *Read.*

### F7 · The cue grid is fixed at 32 cues, and cells are keyed by `[col row]` (alpha-should, lock-in)
- **Where:** `state/domains.clj:17-18`, `:122`, `:233` (8×4 default). Nothing in `src` writes `[:grid :size]` except history restore (`grep` Ran). Vibes, bindings and export all key on `[col row]` (`events/handlers/vibes.clj:181`, `grid_cell.clj:238`). ux-review BL-1 (Critical) and feature #7, which is unplanned.
- **Why it matters:** 32 cues won't hold a set (Beyond pages hold 60 each, and there are many pages). Pages or a cue library changes the saved addressing, which is cheap now and costs a migration after alpha.
- **Fix:** before alpha, decide the addressing (`[page col row]`, or stable cue ids that cells point to). Pages can come later. **S** to decide, **L** to build.
- **Severity:** alpha-should (the decision is close to a blocker). *Read, plus grep (Ran).*

### F8 · The README hides features that exist (alpha-should)
- **Where:** README.md:77 lists the presets without **ILDA** or **Text** (`animation/presets.clj:101-112`, `:118-146`). ILDA import (`views/components/preset_bank.clj:39-46`, `events/handlers/ilda.clj`) and `.ild` export (`grid_cell.clj:238`, `show_table.clj:464`) aren't in the README. README.md:140 says Art-Net timecode "joins the list once the app listens for Art-Net", but nothing listens yet (F10).
- **Why it matters:** ILDA import is how strangers bring in their existing content.
- **Fix:** a README pass, plus a "Supported hardware" section (F1). **S.**
- **Severity:** alpha-should. *Read.*

### F9 · Little content and no way to draw any (later)
- **Where:** 10 presets (`presets.clj:136-146`) and 2 built-in ILDA files, both test patterns (`resources/ilda/`). There's no frame or drawing editor and no SVG, image or logo import. LaserOS ships 7,000+ items, and QuickShow ships its QuickTools and content.
- **Fix later:** SVG path import into the ILDA preset, and a starter `.ild` pack with a licence you're allowed to ship. **M.**
- **Severity:** later. *Read.*

### F10 · Art-Net and sACN input: the codecs exist but nothing listens (later)
- **Where:** `src/laser_show/dmx/` (artnet, sacn, merge, edges). No namespace outside `dmx/` requires it (`grep` Ran). Plan: plans/2026-12-09-protocols/03 P3a, wave 1 built codecs only.
- **Why it matters:** lighting-desk users expect DMX control (QuickShow's Quick DMX). For an alpha, MIDI and OSC cover control.
- **Severity:** later. Note that the P3b DMX personality becomes an outside contract once desks patch it.

### F11 · No controller feedback: MIDI LEDs and OSC labels (later)
- **Where:** nothing in `src/laser_show/input/` sends MIDI or OSC out (`grep -i "ShortMessage|send"` Ran). Protocols P1 `p1-feedback` is open; ux-review feature #13.
- **Why it matters:** a Launchpad shows no pad state. That's expected in a hobby alpha, and annoying.
- **Severity:** later.

### F12 · Calibration: lens distortion isn't a calibration effect, and there's no grid warp (later)
- **Where:** `animation/effects/shape.clj:219-225`: `:lens-distortion` has `:category :shape`, so it can't go in a projector's calibration chain. Pincushion from a projection surface has to be fixed in each cue. There's no multi-point warp (Beyond has one).
- **Fix:** register a calibration-category copy (or let the category list hold both). **S.**
- **Severity:** later. *Read.*
- **Since:** Lens Distortion is deleted (bend-effect, 2026-12-15); a calibration warp would be new.

### F13 · Audio-locked timeline is a non-goal; say how to work around it (later)
- **Where:** README.md:329-342 (no audio playback or FFT). LaserOS and QuickShow build timelines against a song file.
- **Fix:** a short how-to in the README: play the track in REAPER or Ableton, send MTC or LTC, and set the show's TC start. This app has no waveform, so give a recipe for placing cues (tap or record a performance). **S.**
- **Severity:** later. *Read.*

### Cross-references, not new findings
- **"Lasers that never start unasked":** plans/2026-12-03-safe-by-default@5ad5a88d is **Proposed** and awaits the owner (RS-1 and FR-1 are Critical in ux-review). The safety reviewer should rank it. From this lens, an alpha needs at least its "never start unasked" part.
- **No obvious path to light, and no first-run guide:** plans/2026-12-12-simple-ux-review@5257d6b5 S1 (planned only in part). Help → Documentation only opens a URL (`events/handlers/menu.clj:395-401`).

## 3. Alpha cut line

**Must do before alpha:**
- F1: at least one common DAC (Helios or Ether Dream) through a published add-on, and a hardware table in the README.
- F2: dark-means-dark P1–P3.
- F3: a recovery file.
- F7: the decision on cell addressing.

**Should do, or ship as known issues:**
- F4: scanner tuning. The known issue: "corners and blanking aren't optimised; expect tails on fast galvos".
- F5: Stream off while programming.
- F6: check the subnet if a laser stays dark.
- F8: README pass.

**Later:** F9–F13 (content tools, DMX in, controller feedback, calibration warp, the audio how-to).
