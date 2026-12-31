# Manual checks owed: real hardware, a display, a Link peer

**Status:** Open (each check needs equipment the test suites don't have) · **Written:** 2026-11-25, against `f1f553d9` (`master`)
**Supersedes:** `plans/2026-11-24-reactivity-follow-ups.md`, deleted: everything else on it is done (merges `4c5eae64`, `385b6bac`, `9b0758d9`, `b875b628`) · **Related:** H1, H10 and H11 carry the checks the keyboard, output-runtime and zones plans still owe (copied in on 2026-12-01). Each cites its source as `<path>@17e72eab`, which still resolves after a plan is deleted. H9 and H12 carry the rekordbox and output-drivers plans' checks (2026-12-02), cited at `@639000ae`.

None of these can be proved by the unit or headless UI suites. Each needs a projector and an IDN DAC, a desktop where test windows may open, a GPU, or a second Link peer. Paths are under `src/laser_show/` unless stated otherwise. Priorities: **P1** can aim light wrongly or mislead during a show; **P2** is wrong but recoverable; **P3** is cost or cleanup.

## Checklist

| P | Check | Needs | Done |
|---|---|---|---|
| P1 | [H1 · Projector and DAC](#h1--projector-and-dac-p1) | An IDN DAC with a projector (three or four of them for parts of step 3) | ☐ |
| P1 | [H5 · Right-click selection](#h5--right-click-selection-on-a-real-display-p1) | macOS and Windows desktops | ☐ |
| P2 | [H8 · Beat alignment with Link](#h8--beat-alignment-with-a-real-link-session-p2) | Carabiner and a Link peer such as Live | ☐ |
| P2 | [H9 · CDJs and a rekordbox stick](#h9--cdjs-and-a-rekordbox-stick-p2) | A rekordbox 7 stick, CDJs on a switch (a CDJ-3000 and an older player if possible) | ☐ |
| P2 | [H12 · A USB DAC through an add-on](#h12--a-usb-dac-through-an-add-on-p2) | A device-paced USB DAC, its add-on jar (built in its own repo) and a projector; each OS the add-on supports | ☐ |
| P2 | [H13 · An ILDAWaveX16 over ILW](#h13--an-ildawavex16-over-ilw-p2) | An ILDAWaveX16 V2 (firmware 0.2.0) on Ethernet and Wi-Fi, a projector, the ILDAWave add-on jar | ☐ |
| P2 | [H2 · Windowed cell drag](#h2--windowed-cell-drag-test-p2) | A desktop where windows may open | ☐ |
| P2 | [H10 · Held keys and window focus](#h10--held-keys-and-window-focus-p2) | A macOS desktop | ☐ |
| P2 | [H11 · Quit with unsaved changes](#h11--quit-with-unsaved-changes-on-macos-p2) | A macOS desktop | ☐ |
| P2 | [H17 · LTC from a real source](#h17--ltc-from-a-real-source-p2) | A USB audio interface, an LTC generator (ShowKontrol, Reaper, a timecode WAV), a projector; macOS for the permission step | ☐ |
| P2 | [H18 · MIDI Clock and MMC from a DAW](#h18--midi-clock-and-mmc-from-a-daw-p2) | Ableton Live or Logic sending MIDI Clock and MMC, on macOS and Windows | ☐ |
| P2 | [H31 · A MIDI cable pulled mid-press](#h31--a-midi-cable-pulled-mid-press-p2) | A USB MIDI pad controller, better two, on macOS and Windows | ☐ |
| P2 | [H30 · Performance recording on a controller and lasers](#h30--performance-recording-on-a-controller-and-lasers-p2) | A MIDI pad controller, a desktop, and an IDN DAC with two or three projectors | ☐ |
| P2 | [H14 · ILDA test patterns on a projector](#h14--ilda-test-patterns-on-a-projector-p2) | An IDN DAC and a projector whose scan rate can be set to 12 and 30 kpps | ☐ |
| P2 | [H15 · Laser text on a projector](#h15--laser-text-on-a-projector-p2) | An IDN DAC and a projector at 20 to 30 kpps | ☐ |
| P2 | [H16 · Smooth visual editors on a real display](#h16--smooth-visual-editors-on-a-real-display-p2) | A desktop with a GPU pipeline (the owner's Windows box first), an IDN DAC and a projector for step 4 | ☐ |
| P2 | [H20 · Windows folders with OneDrive](#h20--windows-folders-with-onedrive-p2) | A Windows desktop whose Documents folder is redirected to OneDrive | ☐ |
| P2 | [H21 · BLACKOUT's 1 s hold from real controls](#h21--blackouts-1-s-hold-from-real-controls-p2) | A touch screen, a MIDI pad controller and TouchOSC on a phone, with an IDN DAC and a projector | ☐ |
| P2 | [H22 · Diagnostics on each OS](#h22--diagnostics-on-each-os-p2) | An installed build on macOS, Windows and Linux | ☐ |
| P2 | [H23 · Installing the alpha](#h23--installing-the-alpha-p2) | A release's installers, downloaded through a browser onto a real Windows, macOS and Linux desktop; two builds in a row | ☐ |
| P1 | [H24 · First light on each OS](#h24--first-light-on-each-os-p1) | An IDN DAC, a laptop with Wi-Fi and Ethernet, macOS and Windows, the packaged app | ☐ |
| P2 | [H26 · The Abstract preset on a scanner](#h26--the-abstract-preset-on-a-scanner-p2) | An IDN DAC and a projector | ☐ |
| P2 | [H27 · A keystoned Corner Pin](#h27--a-keystoned-corner-pin-p2) | An IDN DAC, a projector and a screen tilted about 20° | ☐ |
| P2 | [H28 · An imported logo and NewStroke text](#h28--an-imported-logo-and-newstroke-text-p2) | An IDN DAC and a projector | ☐ |
| P2 | [H29 · Reveal drawing a shape on](#h29--reveal-drawing-a-shape-on-p2) | An IDN DAC and a projector | ☐ |
| P2 | [H33 · First Light on lasers](#h33--first-light-on-lasers-p2) | An IDN DAC and a projector, better two or more | ☐ |
| P2 | [H36 · Real-time priority through the .deb on Linux](#h36--real-time-priority-through-the-deb-on-linux-p2) | A Pop!_OS and an Ubuntu desktop, with root | ☐ |
| P3 | [H35 · Grid pictures on a real display](#h35--grid-pictures-on-a-real-display-p3) | A desktop with a GPU pipeline, a show with many rows of cues | ☐ |
| P3 | [H6 · GPU memory](#h6--gpu-memory-after-startstop-p3) | A real display (a GPU pipeline) | ☐ |

H2, H5, H10 and H11 all need a desktop session, so they're worth doing at the same sitting.

## H1 · Projector and DAC (P1)

**Why:** the output path is tested against a loopback fake DAC only. The repairs changed what is reported and sent on it, and nothing automated proves light reaches a projector. Nothing the zones plan built has been seen on a laser either.

1. **Frame timing on a DAC** (`plans/2026-11-16-output-runtime/05-phase5-frame-timing.md@17e72eab` §8, "Hardware check, before release"):
   - Compare a 10-point square with a 3000-point frame: small frames repeat, big ones slow down rather than distort, and the status line's fps matches what is drawn.
   - Log the DAC's acknowledge replies. Every 0.5 s, send one channel message with an acknowledge request (0x41) and log the reply (0x47, Hello §6.3). The reply carries the DAC's own latency estimate, its link quality and its error flags (SeqErr, BPErr, LAErr, OVErr, MCLErr). No flag set means the DAC accepts the timestamps, sequence numbers and frame sizes. The app doesn't do this yet: `idn/hello.clj` has `send-rt-channel-message-with-ack`, and nothing reads the reply.
   - 1000-point frames at 25 000 pts/s (drawn at 25 fps, sent at 60): a change shows within about one frame (40 ms). That means the DAC drops older frames rather than queueing them (Stream §3.3). The status line's fps and the show clock's latency both assume it.
   - Quit the app, and separately kill the JVM, while streaming: the projector goes dark within 1 s (Hello §7.2).
   - Two shapes in one frame: the jump between them stays dark, with no line along it. Each jump gets 2 blank points (`concatenate-frames` in `animation/frames.clj`).
   - Record the DAC model and firmware here.
   - **Scan** (`plans/2026-12-22-improvement-review/as-built-w2-discovery.md`): with the DAC on Ethernet and the laptop also on Wi-Fi, Scan lists each DAC once, with all its outputs, in about 3 s. A DAC of several outputs doesn't come back as one "default output" card (its service map arrived).
   - **A broadcast address** (`plans/2026-12-22-improvement-review/as-built-w4-hosts.md`), on each OS, at low power: with the laptop and a DAC on `10.0.0.x/24`, set an enabled laser's host to `10.0.0.255`, then to `255.255.255.255`, then to `239.255.0.1`, and Stream a small cue (under 150 points). The DAC draws it for the two broadcast addresses (a multicast one only if the DAC joined it), and the card says "broadcast address" after the fps. Then stream a cue of 1,000 points: on macOS the card is expected to say "Frame too big", since macOS doesn't fragment a broadcast. Note what Windows and Linux do.
2. **Hidden window** (no DAC needed; `plans/2026-11-16-output-runtime/05-phase5-frame-timing.md@17e72eab` §8, "Hidden-window check, before a show"): stream for a minute with the app hidden and watch each projector's fps on its status line. On Windows, minimize the app, then cover it with a full-screen app; on macOS, put a full-screen app in front. The fps stays as it was with the app in front. Every pacing number so far is from macOS with the app in front, and two things may lower it:
   - on Windows, `LockSupport/parkNanos` rounds to whole milliseconds and depends on the process's timer resolution. JavaFX raises that to 1 ms, but Windows 11 may not honour it for a hidden window;
   - on macOS, App Nap throttles the timers of background apps.

   The show clock's `STALE_MS` (250 ms, `animation/show_time.clj`) is settled after this check.
3. **Zones on real projectors.** They are built in code only, and each phase still owes its look on a laser (`plans/2026-11-19-zones/00-overview.md@17e72eab`, its status line and §4):
   - **Z1 · Safety zones** (`plans/2026-11-19-zones/03-phase-z1-safety.md@17e72eab` §9, §13). At low brightness, at 25 and 40 kpps, draw a blocked area. Sweep a line through it, and play a shape that jumps across it. Nothing lights inside the area, and no light bleeds into it where the beam comes back on. The test pattern and Identify work. What bleeds in decides `edge-dwell`, so note it at each rate.
     - **Overshoot:** at 25, 40 and 60 kpps, a square at the limit and a line that jumps across a blocked area. Note any light past a limit edge at each rate. It decides whether limit edges need a dwell like blocked areas (the owner), and whether `alpha-safety-gaps` P4's 40 000 pts/s warning is the right threshold (`plans/2026-12-13-alpha-safety-gaps/00-plan.md@5ad5a88d` §7.5).
   - **Z3 · Split lasers and the fit guard** (`plans/2026-11-19-zones/05-phase-z3-routing-core.md@17e72eab` §8, §9, §13; R-1 in `plans/2026-11-19-zones/00-overview.md@17e72eab` §7, first in `plans/2026-11-19-zones-needs/07-plan.md@17e72eab` §8). At 25 and 40 kpps:
     - one laser, with a cue whose first track draws a circle into Left and whose second draws a wave into Right: the circle shows in the left half and the wave in the right, both inside the safety limit. The two images don't flicker or look dim (R-1);
     - a 3,000-point cue with Draw fewer points below it (FIT GUARD, Projectors tab) on and off, then with the Master pulled down and up again: the laser's card stays as it was while the show is dark;
     - Identify still works.
   - **Reroute** (zone maps removal, `60f1626e`; zones and zone maps are gone, cues target groups). At 25 and 40 kpps, on three lasers, play a cue whose first item draws into Left and whose second draws into Right. Turn on an effects-grid Reroute cell with Left → Odd and Right → Even: the first item moves to lasers 1 and 3, the second to laser 2, on the next frame, with no flicker; turn it off and they go back. A Reroute with Left → All puts the first item on every laser, drawn once on each. A cue's own Reroute (its Reroute chip) moves only that cue.
   - **Z5 · Zone patterns** (`plans/2026-11-19-zones/07-phase-z5-zone-patterns.md@17e72eab` §13). At 25 and 40 kpps: Alternate (Left ⇄ Right) on one laser puts the picture in its left half, then its right, in turn; a Chase on Every laser runs it across three lasers in order. None of them flickers.
   - **Z6 · Step grid** (`plans/2026-11-19-zones/08-phase-z6-step-grid.md@17e72eab` §8, §13). A grid with rows Left, Right and Center and 8 steps, Left · rest · Right · rest · Left Right · rest · Center · Left Right Center, at 2 steps a beat. On one laser, Left lights the left half, Right the right half, Left Right the whole laser once, and Center the whole laser; a rest is dark. On four lasers, Left lights the left two, Right the right two, and Left Right all four, once each. Then step it by HIT (Step on: HIT): it moves on each HIT and holds between them.
   - **11 · Zone tap reactions**, vibe Phase 8 (`plans/2026-11-19-zones/11-vibe-phase8-zone-effects.md@17e72eab` §12, §13). With three lasers and a cue drawn into All, Zone hop moves the picture to the next laser on each HIT; it sits on the first until the first HIT. With a cue drawing into Left and Right, Zone swap trades what Left and Right draw on each ACCENT, and the next ACCENT trades it back; with a crowd-scanning laser on one side, a new Zone swap leaves that side out. Zone chase runs the All picture across the lasers, one a beat, while FLASH is held. Each FLASH starts it from the first laser, and it's off once FLASH is let go.
4. **The IDN config after an outage** (follow-up N11): while streaming, unplug the DAC's network or power-cycle it, then reconnect. The projector shows the stream again, drawn right, without restarting output (`idn/driver.clj` `send-frame!`: a send that fails leaves the channel config due for the next frame).
5. **Dark on every stop** (`plans/2026-12-13-alpha-safety-gaps/00-plan.md@5ad5a88d` §7.5). At low power with a beam stop, with a bright still frame lit:
   - **An empty frame blanks:** press BLACKOUT. The beam is dark within one frame, and the DAC doesn't keep redrawing the last picture. If it does, stop and report: the safer dark is 2 blanked samples (a sanitizer change, the owner's yes).
   - **Dark before close:** Stream → Stop. Dark at once, with no flash. After alpha-safety-gaps P3, a capture (Wireshark, UDP 7255) shows 3 empty frames and then the close pair.
   - **Quit, kill, cable:** quit the app; separately kill -9 the JVM; separately pull the DAC's network cable. Note the time to dark for each: the last two are the DAC's own timeout. Record it with the DAC's model and firmware.
   - **Sleep and wake:** stream a lit cue, then sleep the computer (close the lid) for a minute and wake it. Note what the DAC showed while asleep. The light doesn't come back on wake: after alpha-safety-gaps P5 no old frame flashes, and after its P6 BLACKOUT is on and the notice names the gap. Do it on macOS and on Windows. This also says whether `System/nanoTime` stopped during sleep (P5's premise).
   - **BLACKOUT while the app is hung:** with the event thread stalled (a debugger pause, or a long Save of a big show), press BLACKOUT from the pad and from a bound key. The beam goes dark at once (the kill latch, alpha-safety-gaps P7); a 1 s hold and release brings it back once the app responds.

**If not:** start from the source named in each step. For step 2, on Windows call `SetProcessInformation` with `PROCESS_POWER_THROTTLING_IGNORE_TIMER_RESOLUTION` (through FFM; the app already enables native access), and on macOS set `NSAppSleepDisabled` in the bundle's `Info.plist`. For Z1, light that bleeds in means `edge-dwell` (1 sample now, `animation/safety.clj`) is too short; if one count doesn't suit both rates or every projector, it becomes a time or a per-projector setting. For step 4, `send-frame!` and `should-resend-config?`.

## H5 · Right-click selection on a real display (P1)

**Why:** the fix (`views/components/list.clj`, `select-for-menu!`) is defensive. The headless robot can't show how a real platform orders the press, the menu and the click: on macOS and Linux the menu opens on the press and its window can take the release, and on Windows the menu comes after the click.

On macOS and on Windows, in the item list of a Cue Chain Editor (open one from a cue cell on the grid; each row has a Target ▸ menu), with at least two items:

1. Select row A, then right-click row B, which isn't selected. B becomes the selection (highlighted, with its settings in the middle section), and Target ▸ sets B's target, not A's.
2. On macOS, Control-click B instead: the same, and B stays selected rather than toggling off.
3. Select A and B together, then right-click B: both stay selected.

**If not:** `select-for-menu!` and `setup-click-handler!` in `views/components/list.clj`.

## H8 · Beat alignment with a real Link session (P2)

**Why:** "Align beats with Link" is tested against an in-process fake Carabiner only. Real clock domains, network jitter and Carabiner's own answers are unverified.

**Setup:** Carabiner (the app starts its embedded one if none is running) and a Link peer such as Ableton Live with Link on and its metronome playing.

1. **Connect:** Settings → Ableton Link → Connect Carabiner, or click the toolbar's Link button while it says "Carabiner not connected — click to connect".
2. **Follow:** click the toolbar's Link button once to enable Link and again for Sync BPM. Check that "Align beats with Link" is on (Settings → Sync Settings).
3. **Beats:** for a minute, watch the toolbar's beat indicator against Live's metronome. Each beat lands with Live's click.
4. **Latency:** set Settings → Advanced → Latency compensation to +100 ms. The app's beats move about 100 ms ahead of Live's. Set it back to 0.
5. **Tempo change:** change Live's tempo, for example 120 → 128. The app's BPM follows and its beats line up again within about a second.
6. **TAP and BPM locked:** while following, TAP and the BPM field are disabled, and a tap from a key or a mapped MIDI/OSC control changes nothing. Turn Sync BPM off: both work again.
7. **Reconnect** (with a Carabiner you started yourself): quit it. The toolbar shows "Carabiner not connected — click to connect", and Link turns off. Start Carabiner again and click the button: it connects, and steps 2–3 work again.

Bars don't need to line up, only beats (bar sync is parked, below).

**If not:** `input/link.clj` (`check-beat!`, `beat-correction`, `aligning?`), `:timing/align-to-link-beat` in `events/handlers/timing.clj`, and `show-time/global-beats-at` in `animation/show_time.clj`.

## H9 · CDJs and a rekordbox stick (P2)

**Why:** the rekordbox readers ran on public and generated fixtures, and the CDJ follow on simulated decks (`plans/2026-11-25-rekordbox-cdj-sync@639000ae`). Nothing automated proves a real stick reads the same, or that a real deck drives a show in time. Details are in that plan's `02-phases.md@639000ae`: R0 (probes k2, k4–k6) and R5 ("Done when"). The software gaps it left are `plans/2026-12-02-cdj-follow-gaps.md@5257d6b5`.

1. **A real stick** written by rekordbox 7 (both libraries): File → Import from rekordbox… lists its playlists and History; titles, BPM and lengths match rekordbox. Note whether OneLibrary's `content.length` is seconds or ms, and what `masterDbId`/`masterContentId` hold (k2).
2. **Signature (k4):** a track imported from the stick, then loaded on a CDJ, is matched by signature (the import row says "Matched by signature" on a second import after the deck has played it, or compare `pdb/track-analysis` with `SignatureFinder` from the REPL).
3. **Follow (R5):** a matched track playing on a CDJ plays its show at the right beat; ±8 % pitch stays in step; moving Master switches shows; on a CDJ-3000 a hot-cue jump moves the show at once; pause goes dark. Record the position jitter (k5) and the latency setting that looks right.
4. **Failure modes (k6):** rekordbox open on the same Mac gives Settings' sentence, not a stack trace; Wi-Fi only finds no players; two interfaces warn. The packaged app (`clj -T:build`) asks for macOS Local Network permission.
5. **OneLibrary-only players** (CDJ-3000X, XDJ-AZ, Opus Quad), if at hand: the deck table says "track not identified" and nothing drives.
6. **Instant double:** with two CDJs, load a track that's already on the other deck (an instant double) and check the new deck shows its title in Settings (metadata vs status ordering; real-peers lane A).
7. **Deck BPM:** Settings → CDJ network's **BPM** reads what the player's own display does (to 0.1), on a CDJ-3000 and an older player: at 0 %, at ±8 % on the fader, synced to a master at another tempo, and paused. It follows a moving fader within about half a second and the window stays smooth. A track rekordbox hasn't analysed, an empty deck, and the fader at −100 % in Wide read "—". If not: `playing-bpm` in `djlink/decks.clj`, `status->map` in `input/djlink.clj` (Pitch1 of the status packet).

## H12 · A USB DAC through an add-on (P2)

**Why:** every output driver other than IDN has run against loopback receivers and recording drivers only. Nothing has proved the add-on path on USB hardware, or a device-paced DAC's `:ready?` (`plans/2026-11-19-output-drivers/02-phases.md@639000ae` D5). The add-on is built in its own repo (OD-8); this repo only fixes what it shows is missing or wrong in the contract (`docs/OUTPUT_DRIVERS.md`), `laser-show.output.api` or the loader, and bumps `api-version` if a fix breaks API 1.

The add-on's driver has a qualified id, `:transport :usb` and `:platforms` for the OSes it ships native libraries for; `:discover` lists devices by the SDK's vendor and product ids, `:ready?` reads the device's status, and `:capabilities` (points per frame, scan-rate range) come from the SDK. At low brightness, on each OS the add-on supports:

1. The jar loads from the add-ons folder (Settings → Add-ons lists it as loaded).
2. Scan finds the device.
3. It streams at 25k and 30k pts/s.
4. Stop goes dark within about one frame.
5. Unplugging it while streaming gives an error status, and other projectors are unaffected.
6. Plugging it back in and pressing Scan resumes.
7. Quitting is clean: no stuck `output-close-*` thread in a thread dump.

**If not:** `backend/streaming_engine.clj` (`:ready?` and reopen), `output/addons.clj` (loading) and `output/discovery.clj` (Scan).

## H13 · An ILDAWaveX16 over ILW (P2)

**Why:** the ILDAWave add-on ([laser-show-ildawave-addon](https://github.com/zbear0808/laser-show-ildawave-addon)) has run only against a fake board that follows the firmware's source, and from the app in test mode on loopback. ILW never replies, so the driver keeps the board's buffer filled from an estimate, and nothing has measured how that holds against a real board's clock. Built from `plans/2026-12-06-ildawave-addon/00-overview.md@c9c7ffb8`; the contract is the add-on's `docs/ilw-contract.md`.

With the jar installed, at low power, with a beam stop:

1. Scan lists the board's ILW output ("ILDAWaveX16 AABBCC"), next to its IDN card; turn on the ILW one only. It streams at 25 k and 30 k pts/s, in 8-bit and 16-bit colour.
2. +x is right and +y is up, with the board's mirror settings off.
3. Dark (BLACKOUT, an empty cue) goes dark at once; the scanners move to the centre without a jump.
4. Stop on the board's web page while the show runs: the beam stays dark and the card says "The board isn't taking points…" within about 4 s; Stop and Stream in Laser Show resumes.
5. Rebooting the board while streaming: output comes back by itself within about 5 s of the board being on the network.
6. A projector at 30 k against a board limit of 25 k (the board's Scanner rating): the card says "Scan rate lowered to 25000"; no cut lines, and `stream_ilw_dropped` stays 0.
7. **Clock drift:** one hour of unbroken lit output at 30 k. Note any flicker (an underrun), and the delay against a beat, at the start and the end. The add-on's `docs/ilw-contract.md` E estimates (*unverified*) underruns after about 20 minutes if the board's crystal runs 50 ppm fast.
8. Wi-Fi: steps 1 and 7 at 8-bit and 64 points a packet.

**If not:** the add-on's `ildawave.ilw.driver` (pacing and the stream cursor), `ildawave.ilw.board-api` (the warnings), and the firmware drafts in the ILDAWave fork's `docs/issue-drafts/ilw/` (branch `ilw/issue-drafts`): 3 is the fix for drift.

## H2 · Windowed cell drag test (P2)

**Why:** only a real window can start a platform drag, so the headless suite skips this test (it logs "Skipping native-cell-drag-clears-on-drop-and-escape-test").

Run, on a machine where windows may open (it moves the mouse, so leave it alone while it runs; `:win` on Windows):

```
clj -M:test-ui:mac-arm -v laser-show.ui-test.grid-test/native-cell-drag-clears-on-drop-and-escape-test
```

It passes with 0 failures.

## H10 · Held keys and window focus (P2)

**Why:** keyboard triggers are tested with the headless robot only. It can't hold a key long enough for the OS to repeat it, or give the focus to another app. A lost release would leave a momentary cue playing after you let go. These are the two manual checks in `plans/2026-11-13-keyboard-focus-window-lifecycle/05-phase5-keyboard-triggers.md@17e72eab` §8, and its §10 says they weren't done.

On a macOS desktop, bind a key first: right-click a cue cell, choose **Configure Controls…**, choose **While held (momentary)**, click **Learn Control…** and press **1**. Close the editor, and make sure no text field (such as BPM) has the focus.

1. **A held key:** hold 1 for a few seconds, long enough for the key to repeat. The cue starts once, plays while you hold, and stops when you let go. It doesn't restart while held.
2. **Focus to another app:** hold 1, and while holding it, click another app's window. Then let go. The cue stops as soon as the app loses the focus. Click back into the app: the cue stays stopped, and 1 plays it again as before.

**If not:** `views/key_triggers.clj` (each window's held keys, `release-all!` and its focus listener) and `decide` in `input/keyboard.clj`.

## H11 · Quit with unsaved changes on macOS (P2)

**Why:** ⌘Q should ask about unsaved changes, as the window's close button does. That was read from the JavaFX jar, not tried with a real keypress: ⌘Q sends every window the same close request, then tells macOS not to end the process (`plans/2026-11-13-keyboard-focus-window-lifecycle/01-phase1-unsaved-guard.md@17e72eab` §8, §10).

On a macOS desktop, start the app with `clj -M:mac-arm:laser-show` (`:mac` on an Intel Mac), not from a dev REPL, so a confirmed exit quits.

1. Edit the show (a cue or the grid, not the rig, which saves itself) and press ⌘Q. The question "Save changes to … before closing?" opens, as it does for the close button.
2. Click **Cancel**. The app keeps running, with your edit.
3. Press ⌘Q again and click **Don't Save**. The app quits.

**If not:** the main window's `:on-close-request` in `views/root.clj`, and `:file/exit` in `events/handlers/menu.clj`.

## H30 · Performance recording on a controller and lasers (P2)

**Why:** performance recording (`plans/2026-12-02-performance-recording/`, merged as `31ba1f0d`, R1's views on `performance-recording/r1-ui`) was tested headless, on a clock ticked by hand and against the loopback fake DAC. Nobody has played a pass on a real controller, judged the overlay and the count-in on a display, or watched a replayed show on lasers. The rules it follows are that folder's `00-overview.md` §7.

On a desktop, with the show clock running, a pad controller learned to HIT, VIBE, FLASH and BLACKOUT, fader 1 learned to a knob, and the projectors at low brightness. In the timeline editor, give one track Records ▸ HIT, one VIBE and Look, one BLACKOUT and one Fader 1, and arm them:

1. **Record:** choose Record ▸ Count in 1 bar and press ● (or F9). The ● blinks orange on the count-in's beats and the Perform tab reads ● COUNT-IN, then ● REC once the pass starts. Play the pads in time and move fader 1: each clip and press grows under the playhead, and when the pass is written nothing jumps; only the rows below a recorded track move down a lane as its take lanes show. With the loop on, each pass becomes a take. With the loop off and Punch on, Record from before the loop brace records only inside it, and Record from past it refuses with a notice.
2. **Timing:** a HIT played on a beat is a press item on that beat (within about 1/32 of a beat at 120 BPM), from the pads and from MIDI alike. Note the input latency setting that makes this true.
3. **BLACKOUT in a pass:** press BLACKOUT mid-pass. The lasers go dark at once, the pass keeps recording, and the dark is a blackout item on its track.
4. **Comp and quantize:** show a track's take lanes, drag a range on a take and press Enter, then try ⌘↓ and ⌘↑; click a take's clip to comp it into the range; ⌘E splits at the cursor. ⌘U quantizes and ⇧⌘U opens its settings; with Record Quantization at 1/16, the next pass is quantized as its own undo step.
5. **Capture:** with the tracks armed and the loop off, play a phrase without pressing Record, then press Capture. A take named "Capture" starts at the bar line before your first press.
6. **Replay on lasers:** play the show back. Its HITs punch, its look plays (the live FX set's point effects stay off its frames; a live Zone hop still narrows it to one laser at a time), a recorded BLACKOUT goes dark, and fader 1's curve dims it. With the live Master at 30 %, nothing gets brighter than 30 %. A VIBE or FLASH press, or a vibe pad, hands the look back and lights Back to show; HIT, ACCENT and a click on an effect cell don't (#30, #31). Back to show gives the show its look again.
7. **A show the CDJs drive** (H9's setup): arm a track on a show that follows a deck and press Record before the deck plays. The Perform tab reads ● REC while it waits, the pass starts with the deck, its presses land on the deck's beats, and Punch doesn't apply.

**If not:** `views/components/visual_editors/timeline/recording.clj` (the overlay, the ●), `timeline/recording.clj` (stamps, passes, Capture), `events/handlers/recording.clj`, `timeline/replay.clj` and `cue-render` in `services/frame_service.clj` (replay), `animation/show_time.clj` (the recording and replay steps).

## H31 · A MIDI cable pulled mid-press (P2)

**Why:** while a MIDI input is connected, the device worker lists the inputs every 3 s and lets go of what a missing one held (`plans/2026-12-22-improvement-review/as-built-w2-inputs.md`, 1.17). The tests pull a fake input. On macOS a probe removed a virtual CoreMIDI source from the real start path and put it back: noticed after 4 s, connected again after 3 s, because the first listing is on the FX thread. Still *unverified*: a real USB cable on macOS, anything on Windows (whether Java's list, `MidiSystem`, drops a pulled input there while the app runs), and whether listing every 3 s disturbs MIDI that is playing.

On macOS and on Windows, with a controller connected in **Settings → MIDI Configuration** and one of its pads learned to a cue as **While held (momentary)**:

1. Hold the pad, and pull the USB cable while holding it. Within about 6 s the cue switches off, the status bar says "MIDI input … is gone", and its row says "Unplugged: connects when it is back".
2. Plug it in again. Within about 6 s it is connected, and the pad plays the cue.
3. With a second controller holding another While-held cue during step 1: that cue stays on.
4. Hold a pad for over 60 s with the cable in: the cue switches off at 60 s and the status bar says so, letting go does nothing, and the next press plays it.
5. Play fast notes and send MIDI Clock for a minute: no note is late or lost, and the BPM is steady.
6. Known limits, to note rather than fix: pull and replug within 3 s, and see whether the pad still plays; with two controllers of the same name, pull the connected one (its name stays listed, so nothing is let go of before 60 s).
7. Quit, pull the pad, and start the app: Settings says "Unplugged: connects when it is back" and the status band's list names it. Plug it in: within about 6 s it is connected, and the pad plays the cue.
8. With **Settings → Timecode** on SMPTE LTC from a USB audio interface, unplug the interface: the signal reads "Input lost", and below it "… isn't there: it opens when it is back". After over 30 s of signal, plug it back: it reads the signal again by itself. Then pull it twice, each within 30 s of its coming back: it says "keeps stopping: press Refresh", and Refresh opens it.

**If not:** in step 1, a cue that goes off only at 60 s means the OS or Java keeps the pulled input listed: the 60 s limit is then the only guard on that OS. Note which, and look at `check-midi!` in `input/devices.clj`. In step 5, raise `plug-check-ms` there. In step 8, if other requests (Refresh, Start Server) wait while the interface is out, listing the audio inputs is slow there: give LTC a longer interval than `plug-check-ms`.

## H14 · ILDA test patterns on a projector (P2)

**Why:** an ILDA clip draws a file's points as they are (`animation/ilda.clj`). Each file is made for a scan rate, and the ILDA test patterns are made to show a scanner's overshoot and its blanking at theirs. Loopback can't show either. From the ILDA import (`plans/2026-12-07-ilda-import.md@ea98ff56`, §7b).

1. Import `test-resources/ilda-files/TEST_12K.ILD` into a cue, set the projector to 12 kpps, and play it. The circle sits inside the square, the lines meet at their marks, and no blanking line shows. Then do the same with `TEST_30K.ILD` at 30 kpps.
2. Play `TEST_12K.ILD` at 30 kpps. It looks worse (more overshoot), but it still draws only where the safety zone lets it.
3. Play `GHOST.ild` (916 frames) looping at 30 fps for a minute. It plays smoothly, and the laser's card shows a frame rate at or above its minimum (the fit guard thins its largest frames at 30 kpps).

**If not:** check the frame in the preview first. If the preview is right and the laser isn't, look at the projector's scan rate setting and the fit guard (`animation/fit_guard.clj`). If the preview is wrong too, the cause is in `animation/ilda.clj`'s `decode-frame`.

## H15 · Laser text on a projector (P2)

**Why:** the Text preset (`animation/text.clj`) draws each letter's strokes with a blanked jump between them, a lit point at most `:point-spacing` (0.02) apart, and no dwell at corners or jump ends. Loopback can't show whether a real scanner draws that legibly, how much a long text flickers, or whether the jumps leave faint tails. From the text cues plan (`plans/2026-12-07-text-cues.md@22cf8d6f`, §7).

1. Play a Text cue saying "HELLO" (Still, the default size) at 30 kpps, then at 20 kpps. The letters are readable from the back of the room, their corners are sharp, and no faint line joins two letters.
2. Type "HELLO WORLD" with Fit to width on, then a 30-character line. The laser's card stays at or above its minimum frame rate, or the fit guard says it thinned it; note the length where the flicker gets distracting.
3. Set Motion to Scroll with the Window at 2.0 and then 1.0. The banner moves smoothly at the show's tempo, nothing is lit outside the window, and its edges cut the letters cleanly.
4. Try Detail at 0.005 and at 0.1: one is dense and dim, the other coarse and bright; note a better default if 0.02 isn't it.

**If not:** check the frame in the preview first. If the preview is right and the laser isn't, a dwell at corners or before a jump (in `draw`, `animation/text.clj`) is the likely fix; if the preview is wrong too, the cause is in the layout or the clipping there.

## H16 · Smooth visual editors on a real display (P2)

**Why:** the timeline-ui work (landed after 21f122b7) made the visual editors compact, sends one drag edit per frame, renders a drag live without writing app state, and takes the cljfx.dev checks out of plain `:dev`. Every figure behind it is headless software rendering, partly on a busy machine; on a GPU pipeline with vsync the display sets the frame gaps. The measurements are §8 of the plan, read with `git show 21f122b7:plans/2026-12-09-timeline-ui/editor-fps-plan.md`, and the probe in `git show 21f122b7:plans/2026-12-09-timeline-ui/editor-fps-findings.md`.

1. Run the app with `:dev` (no `:dev-validate`), open a cue's effect chain, add Rotation, Scale, Hue Shift and RGB Curves, and drag each editor in circles for a few seconds. The handle and its readout follow the mouse with no visible steps; letting go doesn't flash the old value.
2. Do the same with `:dev:dev-validate`: it is slower, but F12 opens the inspector.
3. With a show playing, watch the timeline playhead: it moves evenly, without a stutter every second or so.
4. With a projector on, drag the Rotation dial: the laser follows the drag at the same rate; Esc mid-drag puts it back; Ctrl/Cmd+Z after a drag undoes the whole drag in one step.
5. On Windows, open the timeline editor at its default size and narrower: no icon shows "…", the » menu holds what's tucked, and the compact editors in a timeline card, the cue chain editor and the projectors tab don't scroll. The hue strips have no dark vertical streaks (they show only in headless screenshots).
6. Optional numbers: M1 and M2 of §8 (render pass time and frame gaps during a dial drag), alone on the machine.
7. In the timeline editor, drag along the ruler with a show paused, then playing: the preview (and the projector, if one is on) shows the frame at the pointer as it goes, the drag is smooth, and letting go leaves the show there. Try it on the longest show at hand; headless, the software renderer drew 38 to 52 frames a second.

**If not:** note which editor and which step. A stepped drag with dev-validate off points at the pump in `canvas_interaction.clj`; a jumpy playhead at `clock_view.clj`'s position at the pulse; a flash at release at the settle step.

## H17 · LTC from a real source (P2)

**Why:** the LTC decoder (`input/ltc.clj`) is tested on PCM this repo writes (`test/laser_show/test_support/ltc.clj`); a real interface adds its own buffering, level and filtering, and macOS asks for the microphone the first time a line opens. From the protocols plan (`plans/2026-12-09-protocols/02-phase-p2-smpte-timecode.md`, §8 S9).

1. Feed LTC at 25 fps, then 29.97 DF, into a USB interface; pick **Settings → Timecode → SMPTE LTC**, the interface and its channel. The signal meter reads Signal OK, the readout runs, and a show set to Sync: TC locks within 3 frames of the generator starting.
2. Set the offset to +40 ms, then −40 ms, against a flash cue at a known frame: the flash moves earlier, then later, by about a frame.
3. Pull the cable mid-show: the show carries on for the freewheel time, then goes dark; the readout says Stopped and the meter No signal; nothing hangs, and plugging back in and pressing Refresh, then picking the input again, locks again.
4. On macOS, the first open asks for the microphone. Refuse it: the meter reads No signal and nothing hangs. Allow it in System Settings and reopen: it locks.
5. Note the lag between the generator's frame and the laser's (the decoder stamps each frame by its sample, less the audio Java still has queued; the interface's own buffer is *unverified*), over several minutes and with the machine busy: the lag stays the same, and the show never jumps back a frame; set the offset to cancel it.

Art-Net timecode from a console joins this check once the app listens for Art-Net (P3).

**If not:** a meter at Signal low or too loud points at the input level; a meter at OK with no lock at the decoder's edges (`find-edges`, `input/ltc.clj`): record a few seconds of the signal to a WAV for a test.

## H18 · MIDI Clock and MMC from a DAW (P2)

**Why:** MIDI Clock, its Start/Continue/Stop and MMC are tested with midi-clj's message maps built in the test (`test/laser_show/input/midi_test.clj`), never with a DAW. Java Sound on macOS has had SysEx problems, so MMC there is *unverified*. From the protocols plan (`plans/2026-12-09-protocols/02-phase-p2-smpte-timecode.md`, §8 S9).

1. Send MIDI Clock from Ableton Live or Logic to a connected input; tick **Settings → MIDI Clock → Follow MIDI Clock**. The BPM follows the DAW's tempo to 0.1 BPM within a beat of each change, and doesn't wobble by more than 0.2 BPM at a steady tempo. Link sync turns off.
2. Tick **MIDI Clock transport**: the DAW's Play starts the lasers on its first beat, Stop stops them, Continue resumes.
3. Tick **MIDI Machine Control** and send MMC Play, Stop and Pause (Logic's MMC transmit, or Live with an MMC device): each does what its name says. Repeat on Windows.
4. With Follow and transport on, play a click at 127.95 BPM from the song's start for ten minutes, with a beat-synced strobe: it is still on the click at the end (within about 10 ms, plus the output's own delay). Then stop, move the song to the middle of a bar, and play on: the strobe is on the click again within four bars. Note whether the DAW sends a Song Position Pointer first (Live and Logic, *unverified*).

**If not:** a tempo that never comes is a channel filter or a device the clock doesn't come from; MMC that never arrives on macOS is Java Sound's SysEx (try another interface or the IAC bus).

## H19 · .ild export in other laser software (P2)

**Why:** `.ild` export (`animation/ilda.clj` `encode`, `services/offline_render.clj`) is pinned against the outside files in `test-resources/ilda-files/` and IDTF rev 011, but no other program has read a file this app wrote. From the protocols plan (`plans/2026-12-09-protocols/01-phase-p1-midi-osc-ilda.md`, §10 S10).

1. Export a moving, coloured cue as format 5 and as format 1 (grid cell → **Export .ild…**).
2. Open both in LaserOS, LaserShowGen or Pangolin: each plays as the laser drew it (shape, colours, 30 fps); the format 1 file is never brighter than format 5.

**If not:** a header the program refuses points at `encode`'s header bytes (IDTF §4.2); wrong colours in format 1 at the palette section it writes first.

## H20 · Windows folders with OneDrive (P2)

**Why:** the machine-settings plan (`plans/2026-12-13-machine-settings/@5ad5a88d`) keeps each machine's files in the OS's app folders and points the choosers at Documents. Windows can redirect Documents to OneDrive, and nothing automated runs on such a machine.

On Windows with Documents redirected to OneDrive: the Open and Save As choosers start in the right Documents\LaserShow, and %LOCALAPPDATA%\LaserShow holds rig.edn, recent.edn, settings.edn and addons\.

**If not:** the machine-settings plan's app-dirs module, where it finds Documents and %LOCALAPPDATA%.

## H21 · E-STOP's 1 s hold, and BLACKOUT from real controls (P2)

**Why:** E-STOP clears only when its toolbar button is held for 1 s and let go (`plans/2026-12-15-estop-and-blackout/@a6764777`); BLACKOUT goes dark at every press, and the show clock releases its dark latch once it has drawn the dark. A touch press, a MIDI note and a TouchOSC button each deliver the press and the release differently, and only the fake inputs have been tested.

With a projector streaming: (a) on a touch screen, E-STOP's button held 1 s and let go clears it, and a tap leaves it on with the "hold 1 s" notice; (b) BLACKOUT from a learned MIDI note and from a TouchOSC button goes dark at once on every press, never flashes the old look, and the next cue or Space brings the light back.

**If not:** `vibes/engine.clj`'s E-STOP hold and BLACKOUT, `events/latching.clj` and the show clock's latch release, and the input's release path (`input/`).

## H22 · Diagnostics on each OS (P2)

**Why:** the diagnostics plan (`plans/2026-12-13-diagnostics/@5ad5a88d`) shows a dialog when start fails and opens the log folder, which headless tests can't see.

On each OS, in an installed build: (a) make start fail (another app holding the OSC port, with OSC on): the Alert shows the reason with an expandable trace, and the app exits 1 after closing it; (b) Help → Open Log Folder opens the real folder in Finder, Explorer or the Linux file manager, and it holds `laser-show.log`.

**If not:** `app.clj`'s `-main` and `show-start-failure!`, and `:system/open-folder`.

## H23 · Installing the alpha (P2)

**Why:** the release-build plan (`plans/2026-12-13-release-build/@5ad5a88d`) installs each installer on CI and starts it headless, but a CI runner never shows SmartScreen, Gatekeeper or a firewall prompt, and never installs one build over another. INSTALL.md's steps are written from what those prompts should say.

On each OS, with the installer downloaded through a browser (so it carries the download mark):
1. Follow INSTALL.md word for word: on Windows SmartScreen's **More info → Run anyway** and the Defender Firewall prompt (tick Private networks); on macOS **Open Anyway** in Privacy & Security, then the Local Network prompt, and the microphone prompt once an LTC input is picked; on Linux `sudo apt install ./…deb` and the menu entry. Each prompt reads as INSTALL.md says, and **Scan** then finds a DAC (or, without one, the firewall rule is there).
2. Start menu, desktop shortcut (Windows) and menu entry (Linux) start the app; Help → About names the release's version and commit.
3. Install the next build over this one: it replaces it (one entry in Installed apps, one app in Applications), and the rig, recent shows and settings are still there.
4. Uninstall as INSTALL.md says: the app is gone, and the app folder, the logs and Documents/LaserShow are left as INSTALL.md's table says.

**If not:** a prompt that reads otherwise goes into INSTALL.md; a second entry after an upgrade points at `build.clj`'s `upgrade-uuid` and `package-version`; a missing shortcut at `build.clj`'s `os-args`.

## H24 · First light on each OS (P1)

**Why:** first-light (`plans/2026-12-13-first-light/@5ad5a88d`) words what Scan and Check address found, by the OS's reason. Only real networks and OS prompts show whether the words are right.

1. **macOS, the packaged app's first Scan:** the Local Network prompt appears. Don't Allow gives "macOS is keeping Laser Show off the local network…"; Allow, then Scan, finds the DAC.
2. **Windows:** Cancel on the firewall prompt; Scan then finds nothing and **Check address** answers ("…a firewall is probably dropping the scan's answers"). Allowing the app fixes Scan.
3. **Two networks:** a laptop on Wi-Fi with the DAC on Ethernet: Scan finds it, once (FL1).
4. **A pulled cable:** unplug a DAC's cable and press Stream: the notice names it within 2 s (FL2).

**If not:** `status/words.clj` for the sentence, `output/discovery.clj` for the broadcast addresses, `idn/hello.clj` for the check.

## H26 · The Abstract preset on a scanner (P2)

**Why:** the Abstract preset (`animation/generators.clj` `abstract-frame`, `plans/2026-12-15-abstract-preset/@bd98dd76`) draws Lissajous, rose and harmonograph figures with no corner dwell, and its phases drift every tick. Loopback can't show whether a real scanner draws a dense rose cleanly, or whether the drift looks smooth.

1. At 30 kpps, play the default Loops (the Abstract preset's name in the app), then its looks Figure eight and Clover, and one with Spiral in 0.7, each at 256 and then 512 points.
2. Each draws cleanly, without tails at its tight turns, and the laser's card stays at or above its minimum frame rate.
3. The drift (Twist speed 0.0625) moves smoothly at the show's tempo, with no visible step at a loop.

**If not:** check the preview first. A clean preview and a messy laser points at scanner tuning (`plans/2026-12-15-scanner-tuning/`, whose P4 adds check H25); a step in the drift points at `abstract-frame`'s phase.

## H27 · A keystoned Corner Pin (P2)

**Why:** Corner Pin maps a convex quad by its homography (`animation/warp.clj`, `plans/2026-12-15-projection-geometry/` P2, LE2), so a keystoned picture's lines should stay straight. Only a real screen at an angle shows it.

1. Aim a laser at a screen tilted about 20° up or down.
2. Add Corner Pin to its calibration chain, show the test pattern, and drag the corners until its outer edges sit on the screen's edges.
3. The grid's lines and diagonals stay straight, not bowed, and the centre circle sits where the screen's diagonals cross.

**If not:** note how far the centre sits off. A bowed line points at the convexity check that falls back to the bilinear map (`warp.clj`).

## H28 · An imported logo and NewStroke text (P2)

**Why:** an imported SVG becomes a one-frame `.ild` (`animation/svg.clj`, `plans/2026-12-15-own-content/` P1), and Text draws NewStroke by default (P2). Neither adds corner dwell, and loopback can't show whether the jumps stay dark on a real scanner.

1. Import `test-resources/svg/club.svg` and play it. The red ring and the white wordmark show, and the blank jumps between strokes stay dark.
2. Play a Text cue saying "Café Москва Ελλάδα" in NewStroke at size 0.3. The accents read, and no faint line joins two letters.

**If not:** check the preview first. A clean preview with tails on the laser points at scanner tuning (`plans/2026-12-15-scanner-tuning/`, check H25 once its P4 lands).

## H29 · Reveal drawing a shape on (P2)

**Why:** Reveal (`animation/effects/shape.clj`, `plans/2026-12-15-space-time-modulation/` S1) darkens the hidden part of a path and moves its cut point along it every tick. Only a real laser shows whether the moving cut leaves a bright dot.

1. Play a Circle with Reveal, its End on a Sawtooth with Min 1 and Max 0, so the circle draws itself on.
2. No bright dot shows at the moving cut, and the hidden part of the path stays dark.

**If not:** look at the cut point in `reveal` in `shape.clj`, and at whether scanner tuning's line-end hold (`plans/2026-12-15-scanner-tuning/`, not built yet) fixes it.

## H32 · A browser item on the lasers (P2)

**Why:** the browsers' laser button is checked only against app state and the show clock, never a projector.

With a laser streaming, open the Grid tab's Browser and press an example's laser button (the laser warning sign), then its stop.

- The cue plays on the show's default target only, inside the safety zone, and stops at once.
- The play button beside it lights nothing.
- E-STOP, BLACKOUT, the toolbar's Stop and closing the browser each end it.
- Scrolling a folder of 100 or more cues while a cue plays leaves the output's fps steady.

**If not:** press E-STOP, and report which of these failed, with the log.

## H33 · First Light on lasers (P2)

**Why:** the show a new project comes with was judged from contact sheets, never on a projector.

With a new project and a laser streaming, double-click **First Light** in the Shows tab and watch it through. TAP a faster tempo halfway.

- The lines, fans, ring, star and flower are clean, with no bright tails or flicker in the last section, where up to four pictures share a laser.
- It goes dark for one beat before each drop (beat 4 of bars 16 and 48), fades out over the last four bars and stays dark.
- With two or more lasers, the lines swap between left and right, the fans of each drop's first half between odd and even, and the spiral and fan of its second half (bar 25) trade sides every bar.
- The ring, star and flower are on the middle lasers. With a laser in Graphics and the show's Reroute off, they're on that one instead.
- It follows the tapped tempo.

**If not:** note the bar and which picture, and change the score in `dev/laser_show/builtin_show.clj`.

## H6 · GPU memory after start/stop (P3)

**Why:** each app start/stop cycle leaves about 15 MB of JavaFX ScrollPane viewport-cache images held softly. On the heap they are freed under memory pressure, so they aren't an app leak. On the GPU pipelines they may be textures that heap pressure never frees (OpenJFX JDK-8395377).

On a real display, start and stop the app many times from its REPL (20 or more), showing every tab each time, and watch the app's GPU memory: on Windows, Task Manager → Details, the Dedicated GPU memory column; on macOS, the app's Memory in Activity Monitor. `-Dprism.verbose=true` prints which pipeline is in use. The figure levels off after a few cycles; it doesn't grow by about 15 MB each time.

**If not:** report it against JDK-8395377 with the pipeline and the figures. JavaFX holds those images, not the app.

## H9 · Side panels on a real display

**Why:** the slide was measured on the headless renderer only: gaps between frames were as at rest on the Grid, Zone Groups and Vibes tabs, and a little longer (1 in 10 over 25 ms) in the timeline editor.

Hide and show the preview on a full Grid (Ctrl+Alt+B, ⌥⌘B on a Mac), then the timeline editor's browser and detail panel, with a show playing. Each slides without a visible stutter, and the edges are easy to grab. With the OS set to reduce motion, they appear at once.

**If not:** give the panel `:rest-jumps?` in `state/panels.clj`, so what it sits beside is laid out once instead of at every step.

## H34 · A short buffer on a real FB3 or FB4

**Why:** Settings → Buffer may offer a buffer as short as 15 ms, from simulated sessions on this computer. The network or USB, and what the device does when its queue runs dry, were never measured. A queue that runs dry might hold the last lit point instead of going dark.

Aim at a wall, with nobody in the beam. Set the laser's Lead to 5 and load the computer until the picture breaks up: each gap must be dark, never a still bright point. Then run "Test this computer", use its result, and play a show for 30 minutes with the usual programs open: no flicker.

**If a still point shows:** stop, set the Lead back to 30, and treat it as a safety fault. **If it flickers:** raise that laser's Lead, and the test's margin (`MARGIN_MS`, `output/lead_advice.clj`) needs to grow.

## H35 · Grid pictures on a real display (P3)

**Why:** the cells' pictures were measured on the headless renderer only: at rest they cost its render thread nothing, and a drag or 200 new cues moved the show clock's ticks by no more than the runs' own spread. What the GPU does was not measured, and the machine was not idle.

With a show streaming, open the Grid tab on a show with many rows, scroll it, drag a cue's slider in its editor, and resize the window. Nothing stutters, and the preview stays smooth. On a high-DPI display the pictures are sharp enough to tell cues apart.

**If not:** run with `-Djavafx.pulseLogger=true` and report the slow pulses.

## H36 · Real-time priority through the .deb on Linux (P2)

**Why:** each release build installs the `.deb` on Ubuntu, logs in anew and sees the kernel allow the app's clock. Never seen: the same from a desktop's menu after a restart, with lasers streaming, and system76-scheduler leaving the installed app alone.

On a Linux desktop, better Pop!_OS and a stock Ubuntu, with nobody in the beam:

1. `sudo apt install ./<the deb>`: it says it added you to the group `lasershow`. Restart. `ulimit -Hr` in a terminal says 14.
2. Start Laser Show from the menu and Stream. The log says `threads and their watchdog are real-time; the kernel allows it`, and `ps -eLo comm,cls,rtprio | grep -E 'show-clock|output-|idn-str'` shows `RR` for each.
3. On Pop!_OS, run that `ps` every 10 s for 5 minutes and switch windows meanwhile: always `RR`.
4. With 40 or more IDN lasers set up (spare addresses on your own network do), the same, and the desktop stays usable. If they use over half of the computer, the log says so and they are ordinary for a while.
5. From a source checkout, in the same login, run `clj -M:linux:test -n laser-show.common.process-priority.linux-guard-test`: it passes. A refusal passes too, so do it only after step 2 showed that the kernel allows it.
6. `sudo gpasswd -d $USER lasershow`, restart: the log says RealtimeKit allowed it. `sudo apt remove lasershow`: `getent group lasershow` prints nothing, and both files that INSTALL.md names are gone.

**If not:** keep the log and the output of `ps`. A computer that stops answering in step 4 or 5 is a fault of the watchdog: take yourself out of the group until it is fixed.

## Done since the follow-ups list

- **H7 · CI cache keys:** confirmed on CI run 45714179659 (2026-11-25). Each job restored its own key, for example `Linux-clojure-test-ui-dev-…` and `Linux-clojure-test-build-…`.

## Parked (not now)

- **Bar/downbeat sync with Link.** Skipped for now: beat alignment covers what matters. Bar alignment would ask `phase-at-time <µs> 4` on the same query connection, and needs a rule for when to move the bars.

## Decided (no work)

- **Taps and typed BPMs while following Link's tempo** (Link on with Sync BPM): they do nothing, from the TAP button and the BPM field (both disabled then), a tap key, a mapped MIDI/OSC control or HIT. The tempo and the beats are Link's (`events/handlers/timing.clj`, `views/toolbar.clj`).
- **Undo of a cue move while the cue plays:** the cue stops playing. A rare edge case.
- **An Exit or Open that comes back while the unsaved-changes question is up** (after a slow rig write, or a file picked under it) is dropped: the question on screen stays, and it is pressed again (the owner, 2026-12-23).
- **Whole-grid selectors left on purpose:** `vibe-meter`'s effects side, `vibe-reactions`, `checklist-world`, `effect-ref-inputs`, `vibe-fader-actions`. They were measured, and narrowing them would need a second copy of their rules.
- **UI tests can't start a real Carabiner:** the shared `with-app` fixture refuses `bc/connect`, and a stand-in with no port opens no query connection. Tests that need Link use the fakes in `test/laser_show/input/fixtures.clj`.
- **`new-tick-goes-out-without-the-minimum-gap-test` is a timing test** (`^:timing`): the normal unit run skips it, `clj -M:mac-arm:test-timing new-tick-goes-out` runs it, and CI doesn't.
