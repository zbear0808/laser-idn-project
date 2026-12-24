# Alpha-readiness review: overview

**Status:** Review (2026-12-13): waves 1–2 landed (`f770308f`, `35ca7e51`); wave 3 landed in `6770f13d` (grid-addressing P0–P2; file-format-versions P3–P5 without the add-on API version; grid P3 and file-format P1, P2, P6 dropped; both plans done and deleted)   **Last verified against:** 5ad5a88d

The owner asked what limits a first public alpha. Seven read-only reviewers each took one view (brief: `brief.md`). This review had no separate check round, so a finding marked *Ran* was reproduced by its reviewer and one marked *Read* comes only from reading the code.

| # | View | Blocker | Should | Later |
|---|---|---|---|---|
| 01 | Plans survey | 9 | 3 | 1 |
| 02 | Code that shouldn't ship | 4 | 5 | 0 |
| 03 | Architecture / lock-in | 3 | 5 | 4 |
| 04 | Missing features | 3 (+1 decision) | 5 | 5 |
| 05 | First-time UX | 3 | 8 | 2 |
| 06 | Packaging / release | 6 | 5 | 2 |
| 07 | Laser safety / reliability | 4 | 6 | 1 |

**Deleted once finished (2026-12-24):** `brief-plans.md`, `brief-wave1.md`, `brief-wave2.md`, `brief-wave3.md`, `brief.md`. Read one with `git show 3feab830:plans/2026-12-13-alpha-readiness-review/<file>`.

## The answer

The engine is not what holds the alpha back: per-tick loops catch errors, saves are atomic, the safety zone is the last stage and failures go dark. Five things around it do:

1. **No build has ever shipped** (06 F1–F5). `release.yml` has never run, and there are 0 releases. The installers add no shortcuts, and Windows may lack WiX. `VERSION` is 1.0.0, and jpackage rejects a version starting with 0. A packaged app writes no log file.
2. **Dark doesn't mean dark, and first light is unguarded** (01 F1–F2, 04 F2, 05 #1–2, 07 #2–3). Stop keeps the held cues, so the next click relights them all (*Ran*). BLACKOUT exists only on Perform. Add Manual adds a laser that's On, with a full-range zone (*Ran*). The fixes are planned (dark-means-dark is Ready; safe-by-default waits on decisions 1 and 3), but none is built.
3. **Nothing has run on a real laser** (01 F4, 07 #1). All 18 manual-check rows are unticked, including H1 (quit or kill goes dark, zones, `edge-dwell`). There is also no hazard or disclaimer text anywhere (07 #4).
4. **Files and APIs become contracts** (02 F8, 03 A1–A6, 01 F8–F9, 04 F7). No saved file carries a format version, and an older build silently drops a newer show's fields on Save. The add-on API passes internal frame vectors and has no version. Machine settings (OSC, MIDI, DJ Link) travel inside shows. MIDI bindings have no device. Everything lives in `~/LaserShowProjects`. The grid is a fixed 8×4 keyed by `[col row]`. Whether to cut the Shows stack (halve-review H-1) is still open.
5. **A stranger can't get to light, or recover** (04 F1, 05 #3, 02 F1–F3, 06 F6).
   - Only IDN is built in; the add-ons for Helios, Ether Dream and others aren't linked anywhere.
   - A scan that finds nothing looks the same as no scan, and "Streaming" turns green with no proof a packet arrived. Scan only broadcasts to 255.255.255.255 (01 F6).
   - There's no show autosave or recovery file.
   - Typing `NaN` in a step-modulator Palette field makes the show unsavable for good (*Ran*).
   - The licence is a mess: GPL-3 plus EPL deps with no linking exception, the README says AGPL, and there's no third-party notices file.

## Cross-cutting themes (2+ views)

| Theme | Views | One fix |
|---|---|---|
| Stop/BLACKOUT not dark | 01 04 05 07 | Build dark-means-dark P1–P3 |
| New laser On, full range, no warning | 01 05 07 | safe-by-default P1–P2 (owner decisions 1, 3) |
| No log file in a packaged build | 02 05 06 | Rolling file log at INFO, uncaught-exception handler, Help → Open log folder |
| No show recovery file | 01 02 04 05 | Recovery zip while the show is dirty, offered at start |
| No format version on files / API | 01 02 03 | `:format` + `:written-by`; newer file opens read-only; add-on `:api 1` |
| Machine config in show / folder layout | 02 03 06 | Machine settings file in OS config dir; shows stay in user folder |
| Which lasers work? | 04 05 | Supported-hardware table; link or ship one USB DAC add-on |
| No version in About; debug items in Help | 02 05 06 | Show version; hide debug toggles outside dev |
| Release never built | 01 06 | Run `release.yml` on a branch, fix, smoke-start each launcher |

## Phases

- **Phase 0, decisions (owner):** reverse "No Users Yet" for files and the add-on API at alpha (03 A1/A3); safe-by-default decisions 1 and 3; Shows-stack cut (H-1); grid addressing (04 F7); licence (GPL + linking exception, or another licence); version scheme; whether alpha advertises add-ons.
- **Phase 1, safety (blockers):** dark-means-dark P1–P3; safe-by-default P1–P2; the confirm dialog no longer makes OK the default on safety questions (01 F3); hazard/disclaimer text on first run and in the README; H1 on one real DAC, with new rows for no dark frame before close, an empty frame that blanks, and sleep and wake (07 #5, #6, #9).
- **Phase 2, shippable build (blockers):** release workflow green on all three OSes; shortcuts, WiX and the version; file log plus an uncaught-exception handler plus `-main` catching errors from `start!`; LICENSE and NOTICES; version in About; an install doc for users.
- **Phase 3, lock-in (before outsiders have files):** format stamps; a machine settings file and OS config dirs; MIDI `:device` in bindings; opaque frames for add-ons; logging unknown effects.
- **Phase 4, core loop and recovery:** recovery zip; NaN-proof parse and read-back; scan result in words, and scanning every interface's broadcast address; a Hello ping after Add Manual; a hardware table, plus one USB DAC add-on linked; Help → Documentation going to user docs; a rename that commits on blur.
- **Known issues for the alpha notes:** unsigned builds (Gatekeeper/SmartScreen steps), edits go live (keep Stream off while programming), no point optimisation or corner dwell, up to 100 kpps with no warning, a fixed 32-cue grid if not changed, little content, no audio playback.

## Plans (2026-12-13)

The owner approved the list and chose the licence. **Licence: done.** GPL-3 with two section-7 permissions (one for the EPL and other libraries, one for add-ons under any licence), plus `THIRD-PARTY-NOTICES.md` and `licenses/`, landed on master as `853b99f6`. When a plan below mentions "the `license-exception/notices` branch", it means that commit.

| Plan | Tier | Phases | Blocks on owner |
|---|---|---|---|
| `2026-12-13-alpha-safety-gaps/` | 2 | P0 manual-check rows · P1 Enter never answers a safety question · P2 laser-safety notice and README · P3 3 dark frames before close (C-13) · P4 scan-rate warning · P5 wall-clock stale check · P6 wake turns BLACKOUT on · P7 kill latch | Q1–Q8; P3, P5 and P7 need a safety yes |
| `2026-12-03-dark-means-dark/`, `2026-12-03-safe-by-default/` | 2 | existing plans; behaviour unchanged at HEAD, citations drifted | safe-by-default 1, 3 |
| `2026-12-13-release-build/` | 1 | P1 run release.yml · P2 `build.clj package` task (shortcuts, upgrade UUID, version, JVM flags) · P3 Info.plist, trimmed jar, licence files · P4 launcher smoke · P5 INSTALL.md and known issues | Q1 version scheme, Q2 App Nap |
| `2026-12-13-diagnostics/` | 1 | P1 version in About · P2 log file, uncaught handler, failed-start alert · P3 Help menu · P4 save/open reasons | D1–D4 |
| `2026-12-13-show-recovery/` | 2 | P1 NaN-proof Palette, Path and read-back · P2 recovery writer · P3 restore dialog | Q1–Q5 |
| `2026-12-13-file-format-versions/` | 2 | P1 stamps · P2 newer files read-only · P3 add-on `:api 1` and frame accessors · P4 unknown effects · P5 bad zone goes dark (safety) · P6 AGENTS.md text | Q1–Q6 |
| `2026-12-13-machine-settings/` | 2 | P1 per-OS app folders · P2 `settings.edn` out of shows · P3 MIDI device in bindings | Q1–Q5 (Q1 reverses F-2 of 2026-12-07) |
| `2026-12-13-first-light/` | 2 | FL0 hardware table and walkthrough · FL1 per-interface scan · FL2 Check address · FL3 OS reasons | Q1–Q5 (Q5: do you own a Helios or Ether Dream?) |
| `2026-12-13-grid-addressing/` | 2 | P0 pins · P1 cues by stable id · P2 effects by id · P3 resizable grid | G1–G3, H-1 |

**Merge order.** The first saved format should be final when the alpha is tagged:
1. Now, with no answers needed: alpha-safety-gaps P0 (docs), release-build P1 (run the workflow), and the citation refresh for dark-means-dark and safe-by-default.
2. Safety: dark-means-dark P1–P3, safe-by-default P1–P2, then alpha-safety-gaps P1–P5 (P6 and P7 after dark-means-dark P3).
3. Shapes of saved files: machine-settings P1–P2 and grid-addressing P1–P2 (with H-1 decided), then file-format-versions P1–P5. Stamps go last, so format 1 is born without machine keys or `[col row]`.
4. In parallel with 3, where files don't overlap: diagnostics P1–P4, show-recovery P1–P3, first-light FL1–FL3, release-build P2–P5 (P5 last, since it lists the known issues).

**Watch:**
- After file-format-versions P1, the owner's own unstamped shows and `rig.edn` are refused until `:file/format 1` is added by hand. That plan's Q1 is where to settle it.
- After machine-settings P1, `rig.edn` and `recent.edn` are moved by hand.
- After P3, learned MIDI bindings need re-learning.
