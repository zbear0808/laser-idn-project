# Alpha-readiness review: overview

**Status:** Review (2026-12-13)   **Last verified against:** ae55a75c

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
