# Audit: 00-overview.md

**Status:** Review (2026-12-09)   **Last verified against:** e8e8c886

Auditor: reviewer agent (overview and cross-phase consistency). Read at `87fa771b`, whose code is identical to `e8e8c886`; only plans differ. Ran `clj -M .agents/skills/next-plan/plans_check.clj` before and after the edit: every Depends-on target resolves (`present, Proposed`).

## Findings (most severe first)

### Blockers

1. **DMX out to DMX lasers bypasses the safety zone, and the plan didn't say so.** `00-overview.md` Q-PR-3 (old line 46) and §7.1 assumed outgoing DMX is covered by the safety stage. It isn't: `guard-safety` (`backend/multi_engine.clj:119`) clips *points* this app sends. A DMX laser draws beams from channel values the zone can't see, and many fixtures hold their last values when the signal stops. AGENTS.md § Safety Stage: "anything that lets light reach somewhere new" needs the owner's yes. **Fix (done):** new `Q-PR-0-b` (★ only non-laser fixtures and laser shutters/dimmers towards dark; beam positioning needs its own safety-reviewed plan). *Read.*
2. **Q-PR-7 wasn't a decision.** It had one option and no cost, against planning-guide rule 13. It also mixed up guards: `events/safety_guard.clj` and `events/show_lock.clj` refuse *edits* that come as events (`safety_guard.clj:26-63`), and continuous DMX/OSC values go to the input store, so they never pass those guards. The real open questions were whether a console may *release* BLACKOUT (a DMX level held for 1 s would trip dark-means-dark's planned 1 s hold, its decision 5), and what happens when the source goes quiet. **Fix (done):** rewritten with options A★/B/C. BLACKOUT is cited as `[:vibe-runtime :blackout?]` (`state/domains.clj:122`), toggled through `{:type :vibe :role :blackout}` (`events/handlers/triggers.clj:171`). Source loss is cited to E1.31-2018 §6.7.1. *Read; Web:* https://tsp.esta.org/tsp/documents/docs/E1-31-2018.pdf

### Should-fix

3. **F-5 is built, but the plan said it was still open.** Old Q-PR-5 and the §1 ILDA row said "depend on consolidation F-5 for `:max-points-per-frame` enforcement". F-5 landed in `63d229e6`: `output/driver.clj:228` `frame-limit`, `output/api.clj:82` `cut-frame`, `idn/frame_rules.clj:26`, used at `backend/streaming_engine.clj:146`, `:371`, and documented as contract C-12 (`docs/OUTPUT_DRIVERS.md:151`). The contract is now C-1…C-12, not C-11. **Fix (done)** in the overview. P1 repeats the claim (cross-file). *Read, Ran (git log -S).*
4. **The CITP discovery facts were wrong.** The overview and P5 used `224.0.0.180:4809` with `PNam`. Peers announce with `PINF/PLoc` on `239.224.0.180:4809` (since early 2014). `224.0.0.180` is the legacy address, and `PNam` over UDP 4810 is older still. **Fix (done)** in §1; P5 is a cross-file change. *Web:* https://docs.rs/citp/latest/citp/protocol/pinf/index.html, https://help.malighting.com/grandMA2/en/help/key_network_citp.html
5. **The order contradicted the dependencies.** "Next … start `protocols/p1` off `origin/master`" ignored that P1 depends on tech-debt/03, tech-debt/08 and controls-map, all Proposed and unbuilt. Tech-debt/08 phase A (`input.owner`) is what every new worker should sit on (`08-device-sessions.md:30`). **Fix (done):** I added an order table and named phase A in the header. Next is the ILDA lane, which needs nothing. *Read.*
6. **Root cause 3 was wrong.** It said chase was "hardcoded to `:mtc`". `chases?` takes `#{:mtc :djlink}` (`timeline/playback.clj:87-92`). **Fix (done).** *Read.*
7. **The lint groups don't cover the new directories.** `core-code`, `pure-code` and `device-io` (`.clj-kondo/config.edn:142-156`) name today's directories and device namespaces explicitly. `dmx/`, `citp/`, `ndi/`, `input.ltc` and the senders would escape the dependency bans. **Fix (done):** root cause 5, plus a first-commit step in every phase. *Read.*
8. **P1 put a runtime atom in `events/handlers/`.** P1 plans `events/handlers/feedback.clj` with `feedback/!last-sent`, but the `handlers` group bans `swap!` and `reset!` there (`config.edn:182-195`). **Fix:** the overview §4 now puts the feedback diff under `input/` or `triggers/`; P1 is a cross-file change. *Read.*
9. **The rig placement was underspecified.** `[:dmx :patch]` and `[:gdtf :profiles]` "in `rig_file.clj:28`" need a new domain, a new `rig-paths` entry (`state/rig_file.clj:24`) and a `persistent-state-mapping` entry (`persistent.clj:75-85`), and `rig-file-test` checks that they agree. `rig.edn` is EDN (`persistent.clj:45`), so it can't hold `.gdtf` bytes. **Fix (done)** in §5; P3 and P4 are cross-file changes. *Read.*
10. **Two decisions were hidden in the phase files.** One is where machine-specific device choices live (LTC audio input, network card, NDI source). The other is who sets the BPM when MIDI Clock competes with tap tempo, Link and the CDJs. **Fix (done):** new `Q-PR-0-a` and `Q-PR-0-c`. *Read.*
11. **The tests had no outside pins.** Encoders were checked only against our own decoder, which would share a symmetric mistake (byte order, offsets). Several other test rules were also missing: `open-sweep-test`, `rig-file-test`, seeded walks for the new services, and the fact that `output-runtime-walk-test` doesn't cover them under Q-PR-1★. Only format 5 has an outside `.ild` file (`test-resources/ilda-files/SOURCES.md`; format bytes checked with `xxd`). **Fix (done)** in §7.5 and §8. *Read, Ran (xxd).*
12. **Q-PR-6 had numbers nobody checked.** "~50–150 MB" and "~200 lines" were unchecked, and so was "`ndi-java` / JavaCV" as artifacts. NDI's docs say the headers are MIT for open-source projects and the binaries come under the SDK EULA, and dynamic loading is their documented route. **Fix (done):** I cited NDI's docs, dropped the numbers, and added the naming and trademark cost. *Web:* https://docs.ndi.video/all/developing-with-ndi/sdk/software-distribution, https://docs.ndi.video/all/developing-with-ndi/sdk/dynamic-loading-of-ndi-libraries
13. **The lanes table didn't say who owns the shared files.** P2, P3a and possibly P1 all touch `services/show_clock.clj`, and every lane adds to the `effects` map in `events/core.clj:857`. **Fix (done)** in §10. *Read.*
14. **A macOS packaging risk for LTC was missing.** Audio capture in a jpackage app needs a microphone usage description. **Fix (done):** I added it to Q-PR-4's cost and as a manual check. *Web:* https://bugs.openjdk.org/browse/JDK-8272639

### Nits

15. **Stale line numbers.** `streaming_engine.clj:418-422` should be `:371` for sanitize. `events/core.clj:945-975` should be `:857` (`effects`). `osc.clj:160` isn't a lookup. `ilda_files.clj:55-74` should be `:77-96` for the zip members. **Fixed.** *Read.*
16. **The coverage table left things out.** It skipped the protocols that already ship (IDN, LSPS, Link, Pro DJ Link), MIDI Show Control (the GO/STOP cue messages lighting and laser desks send), and the DB-25 meaning of "ILDA". It also missed that MTC already has a fixed 500 ms freewheel (`input/mtc.clj:35`). **Fixed.** *Read.*
17. **Unverified estimates.** "Saves ~2 days" (Q-PR-2) and similar numbers are gone. Q-PR-2 gained an export-only option, which Q-PR-3 B implies. *Read.*
18. **The `[:backend :input :mtc]` readout already exists** (`domains.clj:547`). The overview now says to extend it rather than add `[:backend :timecode]`; P2 is a cross-file change. *Read.*

## Cross-phase check

- **Decisions vs phase files.** P1 cites Q-PR-1, 5, 7; P2 cites Q-PR-4; P3 cites Q-PR-1, 3, 7; P4 cites Q-PR-2; P5 cites Q-PR-1, 6. These match the overview's *Blocks* lines, with one correction: Q-PR-1 no longer blocks P1, since P1 changes no driver API. The new Q-PR-0-a/b/c must be cited by P2/P3/P5, P3b/P4 and P1/P2 (cross-file).
- **Order and dependencies.** P2 → P3 was only the `OpTimeCode` hook, so P2 now carries an `:artnet` slot fed by hand in its tests, and the P3 transport lane alone waits for it. P4 export needs P3a and P4 import needs P3b. P4's header names P3 as a whole, which is fine.
- **The P1–P5 split.** It is sound in outline: it follows the abstractions (feedback, timecode, universes, profiles, pixels). Two changes are worth making:
  - (a) MIDI Clock and MMC are sync sources. They fit P2 with MTC and LTC, so one phase owns Q-PR-0-c's selector. I left this as a note in §10, because moving them is a P1/P2 edit.
  - (b) P1 is two unrelated things, feedback and `.ild` export. They were already separate lanes. Export can start now.
- **Coverage table.** All ten requested protocols are present, and GDTF is flagged as the reading of "GTDF" (Q-PR-2).

## What I changed (00-overview.md only)

I rewrote it in place and kept the ids Q-PR-1…7.
- I added Q-PR-0-a, 0-b and 0-c and the phase order table.
- I rewrote Q-PR-5, 6 and 7, fixed every `file:line`, and fixed the F-5, CITP and chase-source facts.
- I added root cause 5, the per-phase kondo/AGENTS/reflection steps, the rig placement details, the fail-dark, batch-write and lifecycle invariants, the outside-pin and test rules, the shared-file owners, and the cross-phase note.

## Cross-file changes (for the owners of the sibling files)

- **01 (P1):**
  - Drop "F-5 `:max-points-per-frame`" as open (built `63d229e6`; C-12).
  - Move the feedback diff and `!last-sent` out of `events/handlers/` (kondo `handlers` group).
  - Pin format-4 export against an outside file, since none exists in `test-resources/ilda-files/`.
  - Cite Q-PR-0-c for MIDI Clock.
  - Consider moving MIDI Clock and MMC to P2.
  - Exporting with `:apply-safety? false` writes frames no safety zone checked. That is an owner question for P1.
- **02 (P2):**
  - `:tc` is `{:h :m :s :f}` (`timeline/timecode.clj:38-54`), not `{:hh :mm :ss :ff}`.
  - The LTC sync word bit pattern `0011 1111 1111 1101` is `0x3FFD`, not `0xBFFD` (SMPTE ST 12-1; check it against the spec).
  - Extend `[:backend :input :mtc]` (`domains.clj:547`).
  - Chase sources are `#{:mtc :djlink}` (`playback.clj:87-92`).
  - Add the macOS microphone permission to manual checks.
  - Cite Q-PR-0-a and Q-PR-0-c.
- **03 (P3):**
  - Cite Q-PR-0-a, Q-PR-0-b and the rewritten Q-PR-7 (no release from DMX; dark on source loss, E1.31 §6.7.1).
  - Batch input-store writes per packet (`store.clj:20` does one `swap!` per call).
  - A new rig domain needs `rig-paths` (`rig_file.clj:24`) and the persistent mapping.
  - Add the kondo `device-io` entries.
  - Add a seeded service walk.
  - Depends on dark-means-dark.
- **04 (P4):** `rig.edn` is EDN, so `.gdtf` bytes can't live in it: store them beside it or in the show zip. Import needs P3b; export needs P3a.
- **05 (P5):**
  - CITP discovery is `PINF/PLoc` on `239.224.0.180:4809`, with legacy `224.0.0.180`; `PNam` is the old broadcast.
  - P5b's `:ndi-sample` modulator in `animation/` can't require `ndi.*` (the `pure-code` group bans `device-io`). It has to read frames passed in the way the input store's values are.
  - Cite NDI's distribution terms.

## New owner questions

- **Q-PR-0-a:** Are device choices saved with the show (★) or the rig?
- **Q-PR-0-b:** May outgoing DMX drive non-laser fixtures and laser shutters towards dark only (★), or any channel?
- **Q-PR-0-c:** Is MIDI Clock an explicit sync choice, ignored under Link or a CDJ (★), or does the newest source win?
- **Q-PR-7 (rewritten):** DMX can engage BLACKOUT but never release it, and goes dark on source loss (★); or DMX can release it; or it holds the last values on loss.

VERDICT: 00-overview.md needs-owner
