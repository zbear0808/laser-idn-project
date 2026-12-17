# 07 · Laser safety and reliability on real hardware

**Reviewer:** laser-safety perspective · **Base:** `origin/master` `ae55a75c` · **Read-only.** This is the safety stage (AGENTS.md § Safety Stage): every fix below that touches a safety-stage file or a limit is a proposal for the owner, not a change. Paths are under `src/laser_show/`.

## 1. Summary

The frame path is defensively built: the safety zone is the last stage, every failure I traced (a throwing calibration chain, an unreadable zone, a stalled show clock, a failing driver send) ends in an empty frame, each projector fails alone, and streaming never starts by itself. What limits the alpha is everything *around* that path: **nothing has been seen on a real laser yet** (manual check H1 is entirely open, so the safety zone, `edge-dwell`, "quit/kill goes dark" and "an empty frame is dark" are unproven on a DAC); **Stop and BLACKOUT are not dark-safe** (one grid click relights every held cue; BLACKOUT lives only on Perform) and the plan that fixes it, dark-means-dark, is Ready but unbuilt; **first light is full power over the whole range with no question** (safe-by-default is still Proposed); and **the app ships no laser-safety warning or disclaimer at all**. One-line answer: *a stranger can't safely point this at a laser until H1 is done on one DAC, dark-means-dark P1–P3 lands, first light asks, and the app says plainly that it is not a safety system.*

## 2. Findings

### F1 · Nothing has been verified on a real projector (H1 open) — **Alpha-blocker** · Read
`plans/2026-11-25-manual-checks.md:33-59` (H1, every box ☐). The output path, the safety zone (Z1), `edge-dwell` (`animation/safety.clj:24-28`, "1 in v1; the hardware check sets the real value"), "quit and kill go dark within 1 s" and "after an outage the stream comes back" have run only against the loopback fake DAC. A blocked area that bleeds light at its edge is exactly the failure a stranger can't see coming.
**Fix (M, needs hardware):** before the alpha, run H1 steps 1, 3 (Z1 at least) and 4 on one IDN DAC at low power with a beam stop; record DAC model/firmware; settle `edge-dwell` (owner's yes). Add the rows in F5/F6/F9 below to H1.

### F2 · Stop and BLACKOUT don't stay dark; BLACKOUT isn't on every tab — **Alpha-blocker** · Read
`events/handlers/timing.clj:63-73` sets `:playing? false` but keeps `:active-cues`; `animation/cue_timing.clj:261-274` (`activate-cue`) sets `:playing? true`, so any later cue start (grid click, key, pad, Space, MIDI note) relights **every** held cue (LV-1, still open). Vibe BLACKOUT (`vibes/engine.clj:356-372`) is the same `:playing? false` + `:transport/stop`, so a grid click during BLACKOUT relights too. Esc is a hidden Transport item that is `:disable (not playing?)` (`views/components/title_bar.clj:143-148`), so it can't darken a test pattern; BLACKOUT has no toolbar button or key (LV-2 open). The toolbar's tooltip calls Stop "Stop (blackout)" (`views/toolbar.clj:47`), which promises more than it does.
**Fix (M):** build `plans/2026-12-03-dark-means-dark@5ad5a88d` P1–P3 (owner answered all ★ 2026-12-12, safety yeses included). Until then the known-issues note must say "Stop is a pause; the next cue brings everything back; use Stream → Stop or the hardware interlock".

### F3 · First light is full power, whole range, no question — **Alpha-blocker** · Read
A projector with no `:safety` gets `default-safety` = the whole range (`animation/safety.clj:20-22`), and `apply-safety` returns the frame untouched (`:335-336`). **Add Manual…** adds a laser **On** (`events/handlers/projector.clj:217`, `:227`; FR-1 open); Import/Set up rig bring lasers in as saved (RS-8 open). No per-projector power cap exists: the only dimmers are the calibration RGB curves (identity by default, `:24-36`) and the vibe Master cell (full until moved, `vibes/faders.clj:48-53`). Scanned lasers do come in Off (`projector.clj:105`, `:122`), and Stream is off at start (`state/domains.clj:373`): good.
**Fix (S–M):** safe-by-default P2 (decision 4 ★ Off, decision 5 ★ "ask before a never-set zone turns on") needs the owner's review of the 2026-12-11 rewrite; it is the cheapest big win. Consider (owner, safety stage) a per-projector "max output" scale applied in `projector-frame` before the zone, defaulting low (E3's 10 % idea) — Later if P2 lands.

### F4 · No laser-safety warning, disclaimer or audience-scanning notice — **Alpha-blocker** · Read
`grep` of `src/`, `README.md`, `QUICKSTART.md`, `docs/` finds no disclaimer, no hazard text, no first-run acknowledgement. `LICENSE` is GPL-3 (its §15–16 "no warranty" is generic, not laser-specific). README §"Projectors, Zones and Safety" (`README.md:98`) says "Every frame is clipped to it… a failure goes dark", which reads as a safety guarantee. The app does no MPE calculation, has no static-beam or scan-fail detection, and the zone is enforced on the *commanded* signal, not the beam (F7).
**Fix (S):** (a) a first-run dialog the user must accept, and the same text in README/QUICKSTART and the release notes; (b) the README line reworded to "the software clips what it sends; it does not replace a hardware interlock, scan-fail protection or a qualified operator". Suggested text in §4.

### F5 · Stopping streams sends no dark frame before the close pair — **Alpha-should** · Read + Ran (`clj -M:mac-arm:test -n laser-show.backend.engine-wire-test`: 15 tests, 0 failures; the close-pair test passes as pinned)
`backend/streaming_engine.clj:490-505` (`stop-all!`): the loop exits, then `close!` sends only the IDN close pair (`idn/driver.clj:131-152`). `test/laser_show/backend/engine_wire_test.clj:140-149` pins exactly that: the last messages before silence are the close pair, preceded by whatever lit frame was last. Over UDP a lost close packet leaves a DAC that holds its last frame drawing a **lit** picture until its own timeout (unknown per DAC). Same on app quit (`output_runtime.clj:374-378`, drain 2000 ms) and on kill -9 (no close at all).
**Fix (S, owner: output path next to the safety stage):** on a stop, send 2–3 empty frames ~1 frame apart before the close pair (C-contract row + walk-test step); add H1 rows "Stream → Stop, quit, kill -9, pull the cable: time to dark".

### F6 · "Go dark" is a 0-sample frame; no DAC has confirmed it means dark — **Alpha-should** · Read
Every dark path (stop, stall, provider error, guard failure, recovery) sends `t/empty-frame` (`streaming_engine.clj:321`, `:349`), which IDN encodes as one frame chunk with 0 samples (`docs/OUTPUT_DRIVERS.md:479`). Whether a given DAC blanks on that or keeps redrawing the previous frame is hardware behaviour nothing has checked (H1 doesn't list it).
**Fix (S):** add to H1 "Stop while a frame is lit: the beam goes dark within one frame"; if any DAC holds, the safer dark is 2 blanked samples at the last position (a sanitizer change: owner's yes).

### F7 · Scan rate up to 100 kpps with no warning; zone ignores galvo overshoot — **Alpha-should** · Read
`idn/stream.clj:315-327`: 1 000–100 000 pts/s, default 25 000. A stranger setting 60–100 k on 20–30 k scanners gets overshoot and ringing that can carry light past a limit edge or into a blocked area: the zone and `edge-dwell` act on commanded points, and only blocked areas get a dwell. Limit edges get none.
**Fix (S):** a warning line above ~40 kpps ("check your scanners' rating; the safety zone assumes the mirrors follow"); in the disclaimer, "leave a margin". H1 Z1 at 25 and 40 k decides whether limits need a dwell too (owner).

### F8 · No out-of-band kill: every stop goes through the event thread — **Alpha-should** · Read
Stop, BLACKOUT and Stream → Stop are all events (`events/handlers/connection.clj:12-15`, `timing.clj:63`). The engines read only the show-clock snapshot (`backend/multi_engine.clj:127-146`, `:174-192`), and the show clock keeps publishing if the event agent or FX thread hangs, so a frozen UI or a stuck handler leaves the lasers lit with no software way to stop them. (The opposite freeze is handled: a stalled show clock goes dark after `STALE_MS` 250 ms, `animation/show_time.clj:580-583`.)
**Fix (M, owner: safety stage):** a kill latch (one atom) the Stream button and the BLACKOUT key set directly and `projector-frame` reads first; or at least an event-agent watchdog that darkens output when an event runs over ~1 s. Disclaimer must say a hardware e-stop is required.

### F9 · Sleep, App Nap and wake relight with no confirmation — **Alpha-should** · Read
Nothing handles system sleep: during it the DAC gets nothing (its timeout decides), and on wake the engines resume the live show the moment the clock ticks (stale check only darkens until then). H1 step 2 covers App Nap/Windows timers but not sleep.
**Fix (S):** H1 row "close the lid while streaming; open it": note what the DAC did and whether light returned unasked. Later: drop streaming on a wake gap over a few seconds and ask.

### F10 · Audience protection has holes and covers vibe mode only — **Alpha-should** · Read
`vibes/library.clj:63-80`: `crowd?` reads only the `:crowd-scanning` tag, so a laser in the Crowd Scanning group but untagged gets All cues from vibes that don't allow the audience (RS-1 open). Grid, timeline, CDJ and timecode playback never gate audience lasers (by design, README:106), and Undo can turn a laser back on unasked (ER-1 open).
**Fix (S):** safe-by-default P1 (tightening only, needs no answer) before alpha; say in the disclaimer that audience gating is a vibe-mode convenience, not protection.

### F11 · One slow add-on close delays every later projector's close — **Later** · Read
`stop-all!` closes sessions one by one, each waiting up to `CLOSE_MS` 500 ms (`streaming_engine.clj:32-35`, `:383-398`, `:501-505`); an IDN projector after a stuck add-on gets its close pair up to 0.5 s × n later. With F5's dark frames sent from each engine's own thread before it exits, this stops mattering.

### What holds (checked, no finding)
Per-projector isolation: a throw in calibration, the zone or compose darkens only that laser (`multi_engine.clj:93-102`, `:174-192`). Test pattern clamped 5–50 % in handler and engine (`animation/test_pattern.clj:15-29`, `multi_engine.clj:48`), default 10 % (`state/domains.clj:294`), masked by BLACKOUT (`multi_engine.clj:141`). Sanitizer drops non-finite points and starts dark (`idn/frame_rules.clj:45-60`); over-long frames end dark (C-12). Widening a zone while streaming asks (`events/safety_guard.clj`). Found lasers come in Off; Stream is off at start.

## 3. Alpha cut line

**Before alpha:** F1 (H1 on one DAC, incl. F5/F6/F9 rows), F2 (dark-means-dark P1–P3), F3 (safe-by-default P2, or at minimum Add Manual… Off), F4 (first-run warning + README wording), F10's P1 (S, no decision needed).
**Known issues OK:** F5–F9 if F4's text names them (no software e-stop; dark depends on the DAC; scan-rate margin; sleep). **Later:** F11, a power cap, static-beam detection.

## 4. Suggested alpha warning text (first run, README, release notes)

> **Lasers can blind people and start fires.** This is alpha software. It is not a safety system and has no audience-scanning safety: it does not calculate exposure limits, detect a stopped or slow beam, or know where your scanners really point. Its safety zone clips only what it sends. Use a projector with a hardware interlock, an emergency stop within reach, and scan-fail protection; start at low power with a beam stop; leave a margin around every zone. If the app, the computer or the network stops, what the projector does is up to the projector. Never scan an audience unless you are qualified and it is legal where you are (in the US it needs an FDA variance). Provided without warranty (GPL-3.0 §15–16); you are responsible for how you use it.
