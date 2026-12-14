# 01 Plans survey (alpha readiness)

**Status:** Review (2026-12-13)   **Read at:** `3030d58e` (branch `alpha-readiness/review`; code = master `ae55a75c`)
**Method:** *Ran* `clj -M .agents/skills/next-plan/plans_check.clj` (95 docs, 5 off-format headers), `git merge-base --is-ancestor` on every commit a plan calls landed, `gh run list --workflow release.yml`, and rg in `src/` for each open finding I rate below. *Read* every entry doc, the five UX/plans the brief names, and `2026-11-25-manual-checks.md` in full. No tests run.

## 1. Summary

Most plans are reviews or refactors and don't bear on an alpha. What does is the five 2026-12-03 UX plans: none is started, and two of them, dark-means-dark and safe-by-default, close the Critical findings on Stop, BLACKOUT and where light first goes. The code at HEAD still has every one of those bugs. Every hardware check in the manual-checks file is still unticked, H1 (a real DAC and projector) included. Three things in the tree would be expensive to change once strangers depend on them: the "no versions" policy for show files, rig files and the add-on API; the halve review's open question about cutting features (H-1); and the Proposed plans that would change saved shapes. **One line: the alpha is limited by the unbuilt dark-means-dark and safe-by-default plans plus hardware check H1 that nobody has run. Nothing else in `plans/` comes close.**

## 2. Findings

**F1. Stop and BLACKOUT don't stay dark (dark-means-dark is Ready, with nothing built).** `animation/cue_timing.clj:273` (`activate-cue` sets `:playing? true`), `events/handlers/timing.clj:198-209` (`install-chase` opens the transport with no BLACKOUT check), `state/persistent.clj:220` (New and Open reset `:vibe-runtime`, which turns BLACKOUT off), `views/toolbar.clj:47` ("Stop (blackout)"). One click, key or pad after ■ lights every held cue again (LV-1, Critical). During BLACKOUT a click, ▶ or incoming timecode lights the room. Only MIDI Clock and MMC are guarded (`timing.clj:115`, `9420d0ca`). *Why it matters:* the emergency control isn't one, and it's the first thing a stranger reaches for. *Fix:* build dark-means-dark P1–P3. The owner answered all ★ on 2026-12-12, so nothing waits on a decision. Effort M. **Alpha-blocker.** *Read*

**F2. Light can start where nobody said (safe-by-default is Proposed and waiting on the owner).**
- `events/handlers/projector.clj:217,227`: Add Manual… adds a laser with `:enabled? true` and its zone at the whole range (FR-1).
- `vibes/library.clj:63-65`: `crowd?` reads only the `:crowd-scanning` tag, so a laser that is in Crowd Scanning without the box ticked gets the vibes' All cues (RS-1).
- Import and Set up rig switch lasers on (RS-8), and Undo can switch one back on without a word (ER-1). These are per the plan; I didn't re-check them.

*Fix:* the owner re-answers decisions 1 and 3 (the rewrite of 2026-12-11). Then P1 (S) and P2 (M), which only tighten. P3–P5 can come after the alpha, except P5's format choice (F9). **Alpha-blocker** for P1–P2. *Read*

**F3. Enter allows a safety question** (improvement-review item 1.11, decision 10 unanswered). In `views/dialogs/confirm.clj:80-84`, the shared confirm, used for safety questions too (`:safety-review`), makes OK `:default-button true`. A stray Enter therefore widens a zone. *Fix:* when `safety-review` is set, make Cancel the default button; add a TestFX test. Effort S. **Alpha-blocker.** *Read*

**F4. No hardware check has ever been done** (`plans/2026-11-25-manual-checks.md`: every row ☐). These must pass before strangers use the app:
- **H1.1:** quit or kill the app while streaming and the laser goes dark within 1 s; the jumps between shapes stay blanked; small and large frames stay in time.
- **H1.3 Z1:** safety zones on a real laser at 25 and 40 kpps. This also settles `edge-dwell`, which still has an unchosen value.
- **H1.4:** the stream recovers after an outage.
- **H1.2:** the frame rate holds with the window hidden (App Nap on macOS, timer resolution on Windows).
- **H14.2:** an ILDA file played at the wrong scan rate stays inside the zone.
- **H5:** right-click Target ▸ changes the right item.
- **H10:** a held key or a loss of focus never leaves a cue stuck on.
- **H11:** ⌘Q asks about unsaved changes.

Add dark-means-dark's Esc and the 1 s hold to the list once that plan is built. H8, H9, H12, H13, H15–H19 and H6 can be listed as unverified in the alpha notes. Effort: one sitting with a DAC and two desktops (M). **Alpha-blocker.** *Read*

**F5. The manual-checks file misses the Local Network permission for IDN.** H9.4 covers macOS Local Network permission for CDJs only. A packaged macOS app (jpackage, unsigned) that is refused that permission can't find or stream to an IDN DAC either. *Fix:* add the packaged-app permission prompt to H1, and a sentence to the UI for when it's refused. Effort S. **Alpha-blocker** (a stranger installs the app and nothing is found). *Read*

**F6. Scan sends only to 255.255.255.255** (tech-debt/07 P3, improvement item 2.2, open). In `output/discovery.clj:48-62`, `idn-devices` ignores the `:broadcast-addresses` it is given (`:158`), and the default is `state/domains.clj:306`. On a laptop on Wi-Fi with the DAC on Ethernet, the limited broadcast usually goes out of one interface only. The scan then finds nothing and says nothing (honest-status P3 isn't built). *Fix:* tech-debt/07 P3, or its small part alone: send one scan to each address. Effort S–M. **Alpha-blocker** (the core loop's "connect a projector"); Add Manual is the only way round it. *Read*

**F7. No path to light** (simple-ux S1, ux-review FR-4 and FR-10). Light needs a laser's On box, the small grey Stream button and a cue, while ▶ lights nothing on its own. No plan covers a Go Live control or a first-run checklist. On top of that, default-project phase 3 (richer starter content) is open, and `resources/default-show` is the eight-shapes starter with no projectors. *Fix:* a one-page first-run checklist, plus honest-status P1's "grey for off". Effort M. **Alpha-should** (it's a blocker if no README walkthrough ships). *Read*

**F8. Versions, and what outsiders will depend on.**
- `docs/OUTPUT_DRIVERS.md:12` says "The output API has no version number". The show zip and `rig.edn` carry no format marker (`state/persistent.clj:40-54`).
- AGENTS.md § No Users Yet stops holding the day the alpha ships. After that, each of the Proposed format changes below breaks strangers' files without a word.

*Fix:* before the alpha, decide (a) a show and rig format version and a reader policy, (b) an add-on `api-version` that the loader checks, and (c) how AGENTS.md's rule changes at the alpha. Effort S to decide, M to build. **Alpha-blocker** (it locks in something expensive). *Read*

**F9. Proposed plans that change what outsiders save or call. Decide each before the alpha, or after it with a migration:**
- safe-by-default decision 1 B would drop the `:crowd-scanning` tag from rig files.
- controls-map decision 6 puts bindings in the show (a machine profile would come later and move them).
- plugins (the SCI API and a `scripts.edn` member in the show zip): keep it out of the alpha.
- param-automation P5–P8 add saved keys (C-4 in `docs/RECORDED_SHOWS.md`).
- performance recording: T3, R3 and P3.
- protocols: the P1 OSC feedback addresses (a TouchOSC layout contract), P3c `[:rig :dmx-fixtures]`, P4 GDTF.
- halve-review H-1 would cut the Shows, timeline, recording and automation stack. Cutting it after strangers have shows is worse than now.
- real-peers F1: the engine lifecycle can call `:status` after `:close!` (C-3), which matters to add-on authors.

Severity: **Alpha-blocker** for H-1 and the format decisions, Later for the rest.

**F10. Improvement-review items that still wait on decisions 1–31** (§ 6; only 32 is answered):
- 1.6: a double-click on a filled cell plays it, or switches the Master off (`views/components/grid_cell.clj:87-105`: the first click dispatches `on-click`). Audition P1 covers this.
- 1.7: an OSC fader learned as a key flashes the cue on every message.
- 1.5: the Master isn't last.
- 1.9: the test pattern's 50 % cap comes before calibration (ask-first).
- 1.10: BLACKOUT and keys bound to cells.

*Fix:* answer the decisions, then build them (each is S). **Alpha-should**; 1.7 and 1.9 come close to blocker. *Read* (1.6, 1.11); the others per the plan.

**F11. Work since the last save is lost in a crash.** There is no show autosave or recovery file (ux-review T7, still open; only the rig saves itself). Save itself is safe: staged, read back, then moved atomically (`state/persistent.clj:416-440`). **Alpha-should** (a known-issues note covers it). *Read*

**F12. The release workflow has never run under its current name.** `gh run list --workflow release.yml` returns `[]`. Improvement-review 06 #1 says its jpackage and upload steps have never run, and only the uberjar smoke test runs in CI. No plan covers signing or notarization. **Alpha-blocker** for "install it" (this belongs to whichever reviewer covers packaging). *Ran*

**F13. Stale plan headers. Fix them so that next-plan reads the truth** (all Later, S):
- zones-revisions says "In progress, next is integrating". It was merged (`22a56806`) and then mostly superseded by the zone maps removal (`60f1626e`), and its R-1 check is already in H1.3. Delete it.
- ux-review T7 says there's no Open Recent and that MIDI and OSC are lost. Both have since landed (`f1f4bbcf`, `cb3522e7`).
- improvement-review's "Next" lists items that have landed (1.3 as F-5, `63d229e6`).
- The tech-debt/07 header is off-format. manual-checks' status, "Open", isn't a status word, it has two H13s, and its checklist table leaves out H19.
- zones-needs ("Draft", "Wanted") and live-performance-ux ("Design") are ✗ in plans_check (decision 26).

*Read/Ran*

## 3. Plans table

| Plan | Header | Actual at HEAD | Alpha relevance |
|---|---|---|---|
| 2026-11-19-zones-needs | Draft ✗ | requirements only; zones built, then the maps removed | Later |
| 2026-11-21-live-performance-ux | Design ✗ | nothing built; the designs fed later plans | Later |
| 2026-11-24-plugins | Proposed | nothing built (no SCI dependency) | keep out of the alpha; an outsider API (F9) |
| 2026-11-25-manual-checks | Open ✗ | **0 of 18 done** | **Blocker** H1, H5, H10, H11, H14 (F4, F5) |
| 2026-12-02-cdj-follow-gaps | Proposed | G1 and G2 open (no retry in `events/handlers/djlink.clj`) | should (note: CDJ reconnect needs a toggle) |
| 2026-12-02-performance-recording | Future | Q, T, R, P 1–2 merged (`31ba1f0d`); T3, R3 and P3 wait | Later; saved shape still moving (F9) |
| 2026-12-03-audition | Proposed | nothing built | should (P1 fixes 1.6) |
| 2026-12-03-controls-map | Ready | nothing built | should (a waiting learn takes any press); decide decision 6 (F9) |
| 2026-12-03-dark-means-dark | Ready | **nothing built**; LV-1 confirmed | **Blocker** (F1) |
| 2026-12-03-honest-status | Proposed | nothing built | should: P1 and P3 (a silent empty scan, red for off) |
| 2026-12-03-improvement-review | Review | phase 0 and much of phase 1 built; decisions 1–31 open | 1.11 **Blocker**; 1.6, 1.7, 1.9 should (F3, F10) |
| 2026-12-03-safe-by-default | Proposed | nothing built; FR-1 and RS-1 confirmed | **Blocker**: P1 and P2 (F2) |
| 2026-12-03-ux-review | Review | its 5 plans not started; T7 stale | the source of F1, F2 and F7 |
| 2026-12-03-zones-revisions | In progress | **Done** (`22a56806`), then superseded (`60f1626e`) | delete; R-1 is in H1 |
| 2026-12-04-default-project | In progress | P1 and P2 merged; P3 (starter content) open | should (F7) |
| 2026-12-04-frame-copying | Future | P1–P5 merged; P6–P8 wait on Q7–Q9 | Later |
| 2026-12-04-param-automation | In progress | P1–P4 merged (`29ccda4c`); P5–P8 open | Later; format still moving (F9) |
| 2026-12-04-tech-debt | Review (13 plans) | 13 done; 04, 09 and 11 partly; 05, 06 and 12 open | 07 P3 **Blocker**-ish (F6); the rest Later |
| 2026-12-07-consolidation-review | Review / 12 In progress | waves 1–3 merged; 12's § 12 left | Later |
| 2026-12-07-survey-followups | Proposed | Q1 open; items 1–8 open (item 8 a lifecycle flake) | Later (item 8 should) |
| 2026-12-09-protocols | In progress | wave 1 merged (`5ef3d8be`); DMX codecs have no src caller | Later; don't ship DMX out (Q-PR-0-b) |
| 2026-12-11-shrink-followups | Future | none started | Later |
| 2026-12-12-halve-review | Review | P0 merged; H-1 and H-3…H-6 open | decide H-1 **before** the alpha (F9) |
| 2026-12-12-simple-ux-review | Review | § 5 open | S1 should (F7) |
| 2026-12-13-real-peers | Proposed | F1, F2 and F4 open | F1 should, for add-on authors |

## 4. Alpha cut line

**Before the alpha:**
- dark-means-dark P1–P3 (F1)
- safe-by-default P1–P2 (F2)
- Enter can't answer a safety question (F3)
- an IDN scan on every interface (F6)
- the H1, H5, H10, H11 and H14 sitting, plus the Local Network check (F4, F5)
- a release build that installs (F12)
- the decisions on versions and on H-1 (F8, F9)

**Known issues that can ship:**
- no autosave (F11)
- honest-status's band and problems list
- audition, and the double-click bug (F10's 1.6)
- controls-map
- CDJ retry
- the unverified H8, H9, H12, H13 and H15–H19 integrations
- protocols, DMX, recording and automation polish
- all of tech-debt and consolidation except 07 P3
