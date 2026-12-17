# UX review 08: When things go wrong (errors, recovery and trust)
**Status:** Review (2026-12-03)   **Last verified against:** 426648c2

## 1. Summary

The app protects its files well. Saves are atomic and read back before they replace the file. The rig file keeps a backup, and an unreadable one is set aside. The unsaved-changes guard and the rig report on Open are specific and give a fix for each problem. Error *communication* is weak, though. Almost every failure is a 6-second line at the bottom-left of the status bar. That line shrinks first when space runs short, and it drops the reason: "Could not open ux-tour-broken.zip", cut to "Could no…". The reasons go to a console log that a packaged app doesn't show. On the Grid and Perform tabs, a laser that fails is a red pill and a hover tooltip. A laser that is switched off can still read "Streaming · 60 fps", because nothing reads the DAC's reply. Two things matter most:

- Undo can switch a laser back on without asking and without saying so (ER-1).
- A show's work since the last Save has no autosave or recovery (ER-6).

## 2. Persona and method

**Persona.** Two people:
- **The 11 pm operator.** Something breaks mid-show: a laser goes dark, a controller dies, a file won't open. They need to know what broke, whether light is going where it shouldn't, and the one thing to do next, from a step back and in seconds.
- **The programmer.** A week of cues, vibes and shows lives in one `.zip`. They need to trust that nothing is lost, that Undo does what it says, and that a failure says why.

**Journeys walked** (code traced from view, to event, to handler, to effect):
1. One of four lasers fails while streaming: Grid, toolbar, status bar, Projectors card, inspector.
2. Every laser fails (cable out), and the Perform tab's NO OUTPUT banner.
3. A laser is unplugged but sends still "succeed".
4. Open a file that isn't a project. Save to a folder that refuses the write.
5. The app or the machine dies mid-edit, then restarts.
6. Undo and Redo across tabs, including rig steps.
7. Destructive actions: Remove projector, Delete group, show and vibe, Clear Cell.
8. Connections: a scan that finds nothing, MIDI unplugged, the OSC port in use, Carabiner missing or dropping, CDJs lost, a rekordbox read error, an add-on that fails.
9. An effect that throws while a cue plays.
10. The rig file locked, from a newer build, or unreadable at start.

**Screenshots read:**
- `extra/`: `projectors-laser-error.png`, `grid-with-one-laser-erroring.png`, `open-broken-project.png`, `settings-full-with-osc-defaults-and-cdjs.png`.
- `populated/`: `grid.png`, `projectors-selected.png`, `settings-full.png`, `after-opening-other-rig-project.png`.
- `dialogs/`: `unsaved-confirm.png`, `rig-report-on-open.png`.
- `first-run/`: `grid.png`, `menu-edit.png`, `menu-file.png`.
- `small-1280x800/`: `grid.png`, `perform.png`, `projectors-selected.png`.

The tour ran in dev mode, so the status bar also carries the frame times (`status_bar.clj:274`). A release build hides them and has more room.

**Code read:**
- Views: `views/status_bar.clj`, `toolbar.clj`, `components/rig_strip.clj`, `rig_file_status.clj`, `preview.clj` (the thumbnails), `dialogs/unsaved_confirm.clj`, `confirm.clj`, `rig_report.clj`, `tabs/perform.clj`, `components/title_bar.clj`.
- Events: `events/core.clj` (effects), `helpers.clj`, and `handlers/` `menu.clj`, `files.clj`, `history.clj`, `projector.clj`, `rig.clj`, `rig_autosave.clj`, `input.clj`, `timing.clj`, `djlink.clj`, `addons.clj`, `vibes.clj`, `shows.clj`, `grid.clj`; `events/safety_guard.clj`, `show_lock.clj`.
- State: `state/persistent.clj`, `history.clj`, `rig_store.clj`, `rig_file.clj`, `migration.clj`.
- Output and input: `backend/output_runtime.clj`, `output_errors.clj`, `idn/driver.clj`, `input/midi.clj`, `devices.clj`, `djlink.clj`, `output/discovery.clj`.
- Rendering: `services/show_clock.clj`, `services/frame_service.clj`, `animation/effects.clj`.
- Also `app.clj` and `resources/logback.xml`.

**Prior work checked:**
- `plans/2026-11-21-live-performance-ux/@5257d6b5` (P6, P8, and the design language's status band and honest tiles).
- `plans/2026-11-07-improvement-review/@e842569c` 01, 02 and 04.
- `plans/2026-11-25-manual-checks.md` (H1, H11).
- `plans/2026-11-19-zones-needs/08-rig-setup-ux-future.md@5ad5a88d` (P-6, R-4).

## 3. Findings

### ER-1 · Undo and Redo can switch a laser back on, with no question and no word on screen
- **Meets:** The operator turns Stage Left off because it is hitting the balcony. They edit a cue, then press ⌘Z twice to take back the edit. The second ⌘Z undoes "Turn Projector On or Off", and Stage Left lights again. Nothing on screen says so. The Edit menu names the step ("Undo Turn Projector On or Off", `first-run/menu-edit.png` shows the menu), but a shortcut never shows the menu. The same happens when Undo brings back a removed laser that was on, Redo replays "On", or Undo takes "Scans the audience" or "Exclude from All" off again.
- **Code:**
  - One undo stack holds show and rig edits: `state/history.clj:21-38`, where the rig is "Undoable, but never unsaved".
  - "On" is a plain undoable rig edit (`handlers/projector.clj:545-554`; label at `handlers/history.clj:287`).
  - The only question Undo asks comes from `ask-first-if-it-grows` (`handlers/history.clj:146-173`). It goes through `guard/growing` (`events/safety_guard.clj:62-71`), which looks only at projectors that were *outputting before* and whose zone *widens*. A laser that was off, or was removed, is never asked about.
  - `apply-restore` only logs what it undid (`handlers/history.clj:136-144`).
  - The output sync then starts the laser's engine (`events/core.clj:938-940`).
- **Why:** Undo is the programmer's reflex and the operator's panic key. Here it turns light back on where the operator had just made it dark. The laser's own safety zone still clips the light, so it can't go outside that zone. It does contradict the operator's last deliberate safety action. SHOW LOCK refuses Undo, but only while the lock is on.
- **Severity:** High. It is borderline Critical: it can put light where the operator has just stopped it. Needs owner's yes for any change. **Code** (traced, not run). **Prior:** none. D-28 (zones plan) covers zone growth only.

### ER-2 · "Streaming" means the driver call returned, not that a laser is drawing
- **Meets:** Every card reads "Streaming · 60.4 fps" with a frame thumbnail, and the toolbar says "Streaming to 3 of 3" (`populated/projectors-selected.png`). For IDN over UDP, that is true as soon as the OS accepts the packet. The thumbnail's tooltip admits it: "Frame passed to the last driver call that returned normally. Device delivery is not reported." (`views/components/preview.clj:225-227`). A laser whose cable is pulled at the far switch, or that is switched off, often still shows green. Whether the send fails depends on the OS and the network.
- **Code:** `idn/driver.clj:201-236` sends and never reads. Nothing reads the IDN-RT acknowledge (0x41/0x47; manual checks H1 step 1). The card's state comes from the engine's stats and errors only (`backend/output_runtime.clj:256-283`).
- **Why:** At 11 pm, "it says streaming but the laser is dark" sends the operator to hunt in the wrong place: cues, the Master fader, BLACKOUT. The screen can't tell "the app sends" from "the laser draws".
- **Severity:** High. **Inferred** (OS send behaviour) and **code** (no reply is read). **Prior:** 04 #16 and MR5's acknowledge step. Errors now reach the cards (partly fixed), but link truth is still open. P6 is still open for this case.

### ER-3 · A failing laser is nearly invisible on the tabs where the show runs
- **Meets:** In `extra/grid-with-one-laser-erroring.png`, Balcony has failed. The Grid shows:
  - a red pill and "Streaming to 3 of 4 · 1 error" at the top right, which doesn't name the laser;
  - "Output: 59.4–59.7 …" in red at the bottom right, cut off. It is the fps of the *working* lasers, coloured red;
  - a 2×2 preview of Master and the three healthy lasers. Balcony isn't in it.

  The name and the reason are in a hover tooltip. The label isn't clickable. The LOW FPS chip beside it *is* clickable and opens that laser's card.

  On Perform, the busker's screen, the output is a small grey line: "Output: Streaming to 3 of 3" (`small-1280x800/perform.png`). The red NO OUTPUT banner comes only when streaming is off or no laser is enabled, never for errors. Even "0 of 4 streaming · 4 errors" (every laser failing, cable out) shows no banner.
- **Code:**
  - Toolbar label: `views/toolbar.clj:292-297`, a tooltip only. The `:ui/reveal-projector` link exists for LOW FPS (`toolbar.clj:259-275`) and the "Projectors…" link appears only in `:idle` (`:298-304`).
  - Perform banner: `subs.clj:2928-2931`, with `case` cases for `:stopped`, `:stopping` and `:idle`, and nothing for `:error`.
  - Perform status line: `views/tabs/perform.clj:173-176`, with no error style.
  - Status bar: `status_bar.clj:214-229`.
- **Why:** The operator learns that a laser failed only by noticing a small red word and hovering over it. The most dangerous case, every laser failing, is quieter on Perform than "streaming is off".
- **Severity:** High. **Seen** and **code**. **Prior:** P6. The design language's "status band: LIVE, DEGRADED…" and "honest laser tiles" (live-performance-ux README §2) are not built.

### ER-4 · Laser errors are Java exception text, cut before the useful part
- **Meets:** Balcony's card reads "Error: java.net.UnknownHost Exception: …" in three red lines (`extra/projectors-laser-error.png`). The cut hides the only useful part, the host name `balcony-laser.invalid`. The inspector below shows the Host field with no hint beside it. The Identity line says "IP balcony-laser.invalid" for a host name. The thumbnail caption says "Unknown".
- **Code:**
  - Messages are a Throwable's class and message by design (`backend/output_errors.clj:23-34`).
  - `rig_strip.clj:83` prefixes them with "Error:".
  - Card text is capped at three lines (`rig_strip.clj:205-208`).
  - The Identity label is built at `routing/rig.clj:206`.
  - Thumbnail captions are at `preview.clj:215-223`.
- **Why:** "UnknownHostException" is a programmer's word. The operator needs "Can't find balcony-laser.invalid on the network: check the host name". The app already writes such sentences elsewhere:
  - Pro DJ Link: "Lost the CDJ network. Check the cable, then…" (`input/djlink.clj:69-91`);
  - the rig file: `rig_store.clj:61-70`, 95-102.
- **Severity:** High. **Seen.** **Prior:** 04 #16 (status now reaches the UI; the wording is new).

### ER-5 · Failures are a 6-second line that shrinks first; reasons are dropped, and there is no log file
- **Meets:**
  - **Open:** opening a file that isn't a zip gives "Could not open ux-tour-broken.zip" in red, cut to "Could no…" at the bottom left (`extra/open-broken-project.png`). It goes after 6 s. The reason (not a zip, a damaged member, a newer format) is never shown.
  - **Save:** a failed save says only "Could not save friday.zip".
  - **Scan:** scan failures and driver warnings are this same line.
  - **Startup:** the rig file's recovery message is this line too: "Your rig file couldn't be read, so its backup from 3 Dec 14:02 is in use…" It stays 6 s, from the moment the window opens. The startup scan, about 3 s later, can replace it.
- **Code:**
  - The line: `events/helpers.clj:69-87` (6 s; one slot; each new notice replaces the last); `status_bar.clj:61-84` (no min-width, so it gives way first; a click dismisses it).
  - Open: `menu.clj:276-280`.
  - Save: `menu.clj:309-315`.
  - Reasons are only logged: `persistent.clj:412-425` (`read-project` returns nil) and `:443-486` (`write-project!` returns false); `events/core.clj:343-369` passes only `:file-path` on.
  - Logging is a ConsoleAppender only (`resources/logback.xml:4-13`). A packaged app shows no console.
  - Startup: `app.clj:205-212` posts the rig notice, then `:278` scans; `discovery.clj:22-25` waits 3 s; `projector.clj:270-272` can post a notice.
- **Why:**
  - The programmer can't tell a broken file from a wrong file or a full disk.
  - The operator who looked away misses the message entirely.
  - The rig recovery message is safety-relevant: older zones are now in use.
  - The rig writer already turns exceptions into short reasons (`rig_store.clj:61-70`); the project path doesn't reuse it.
- **Severity:** High. **Seen** (the Open notice), **code** (the reasons and the log), **inferred** (the scan replacing the startup notice). In the dev-mode capture the notice is cut at 1280 px; a release build hides the frame times, so it would likely fit. **Prior:** P6 says notices were fixed for *truth*, but their lifetime and reasons are new findings. 02 #7's "no user feedback" is fixed, since a notice now exists.

### ER-6 · No project autosave, no crash recovery, no Open Recent; a show that was never saved doesn't say so
- **Meets:** The rig saves itself. The show saves only on File → Save. If the JVM crashes or the power strip is kicked, everything since the last Save is gone. On restart the app opens the starter project, not the last file (`first-run/menu-file.png`: New, Open, Save, Save As, Import, Exit; there is no Open Recent). Until a project has a file, the status bar's right end shows nothing; only the title's "*" says there are unsaved changes (`extra/open-broken-project.png`).
- **Code:**
  - Start: `app.clj:168-177`, 237 (always `starter-state`).
  - No autosave or recovery anywhere: grep for autosave, recover and backup finds only the rig (`state/rig_store.clj`).
  - File menu: `title_bar.clj:61-99`.
  - `status_bar.clj:235-253` returns nothing when `has-project?` is false.
- **Why:** A week of programming is safe on disk, because the save is atomic and checked. Work since the last Save has no net. The rig already shows how to do it: a write half a second after each change, a `.bak`, and a recovery notice.
- **Severity:** High. It is not Critical because the saved file is never damaged (`persistent.clj:443-486`, `menu.clj:282-307`) and the dirty flag clears only after a successful write. **Code.** **Prior:** none open. 02 M3 step 4 (async I/O) is deferred and not the same thing.

### ER-7 · "Same laser, new address" recovery loses the laser's safety zone
- **Meets:** A device that sends no unit id gets a new DHCP address. The inspector warns about this: "the device sends no unit id, so a new address makes it a new laser" (`populated/projectors-selected.png`). The next scan adds a *new* card. It is off, with the default calibration and the full default safety zone. The old card keeps the real zone and its blocked areas, and goes amber with "Not found in the last scan". The obvious fix is to tick On on the new card and Remove the old one. That drops the blocked areas. The Remove dialog says "Its calibration goes too…". It doesn't mention the safety zone, or that Undo brings it back.
- **Code:**
  - New identity: `routing/rig.clj:777-779` (`[:host address n]` when there is no unit id).
  - New laser: `handlers/projector.clj:172-188`, then `animation/safety.clj:19-21,71` (`default-safety`, the full area).
  - Remove dialog: `handlers/projector.clj:669-693`, text at `:686`.
  - The correct fix, editing Host on the old card, has no prompt.
- **Why:** The recovery path most likely at load-in leads to a laser with no blocked areas, which can light the balcony.
- **Severity:** High. **Inferred** scenario, **code** for each step. **Prior:** P-6 and 08 R-4. These are fixed for unit-id devices (zones D-23), but the fallback's "manual 'this is the same unit' action" (`08-rig-setup-ux-future.md:268`) is still open.

### ER-8 · An effect that throws while playing is skipped silently; a failing Intensity effect fails bright
- **Meets:** If an effect throws, the effect is skipped and the frame passes on as it was. If a cue's render throws, the cue draws nothing while its cell stays lit. No screen says which cue or effect failed. Inferred: if the Master's Intensity effect, on fader 1, throws, the lasers run at full brightness while the fader reads 0.
- **Code:**
  - Effects are skipped one at a time: `animation/effects.clj:374-391`, 441-449.
  - Item and global chains pass the frame through: `services/frame_service.clj:238-244`, 318-330.
  - A failed render gives `{}`: `services/show_clock.clj:93-100`.
  - The `[:render …]`, `[:effect …]`, `[:item-effects …]` and `[:global-effects]` keys never reach the UI. Only the safety, engine, provider, projector-effects and calibration keys do (`output_runtime.clj:256-283`).
  - BLACKOUT and Stop are gates outside the chain (`multi_engine.clj:206-211`), so they still work.
- **Why:** The programmer can't find a broken cue. The operator's main dimmer can stop working, and no one is told.
- **Severity:** Med. It is High if an Intensity effect can throw in practice; I found nothing that makes one throw. **Code** and **inferred.** **Prior:** 00-overview row 16, the decision to "skip only the failing effect" (645da70). Whether an intensity effect should fail dark needs owner's yes.

### ER-9 · Connection losses mid-show are silent
- **Meets:**
  - **Carabiner:** if it drops while the app follows Link, Link turns off and the BPM stays where it was, so the beats drift away from the DJ. The only sign is the toolbar's Link button losing its highlight.
  - **MIDI:** an unplugged MIDI controller isn't detected. Settings keeps its green dot and "Disconnect", and Perform still says "MIDI: <name> ✓".
  - **CDJs:** losing the CDJ network gets a good sentence, but only as a 6-s notice and a line in Settings, while the show that follows the CDJs goes dark.
  - **OSC:** "Could not listen for OSC on port 9000" doesn't say the port is in use or suggest another one.
- **Code:**
  - Carabiner: `handlers/timing.clj:393-402` shows a notice only when the connect was asked for by hand.
  - MIDI: `input/midi.clj` has no presence poll; `connected-devices` changes only on a request (`handlers/input.clj:127-165`); Perform shows it at `perform.clj:180-182`.
  - CDJs: `handlers/djlink.clj:184-195`.
  - OSC: `handlers/input.clj:218-221`, from `input/devices.clj:180-182`.
- **Why:** Each loss changes the show (off beat, dead pads, dark) without saying why. The operator learns the cause by elimination.
- **Severity:** Med. **Code** (Carabiner, OSC, CDJ) and **inferred** (MIDI unplug).

### ER-10 · A scan that finds nothing says nothing
- **Meets:** Scan turns into "Scanning..." and then back into "Scan". The header still says "No lasers yet: Scan finds them, or add one with Add Manual..." It gives no hint: same subnet, wired versus Wi-Fi, UDP 7255 blocked by a firewall, or the laser's IDN turned off.
- **Code:** `handlers/projector.clj:270-273` (no notice when there are no warnings or moves); `rig_strip.clj:105-114` (the header ignores `[:rig-ui :scanned?]`).
- **Why:** This is a dead end at load-in, the moment the operator is most rushed.
- **Severity:** Med. **Code** (not captured).

### ER-11 · Red means both "off" and "failing"
- **Meets:** A fresh install shows a red pill next to "Not streaming" (`first-run/grid.png`). A laser failing shows the same red pill (`extra/grid-with-one-laser-erroring.png`). Settings uses grey for its off states (`populated/settings-full.png`).
- **Code:** `toolbar.clj:240-243`, where `:stopped` and `:error` both fall to `status-indicator-disconnected`, which is `accent-danger` (`css/layout.clj:59-60`).
- **Why:** If the pill is red while nothing is wrong, the operator learns to ignore red, and then misses it when a laser really fails.
- **Severity:** Med. **Seen.** **Prior:** P6.

### ER-12 · Two buttons are called "Stop"
- **Meets:** The transport's Stop at the left is a blackout that holds the cues (Escape). The "Stop" at the right, beside "Streaming to 3 of 3", closes every laser's stream; Stream then restarts the engines ("Starting…") (`populated/grid.png`).
- **Code:** `toolbar.clj:51-58`, 305-315.
- **Why:** Under stress the operator presses whichever Stop is nearest. Both make the stage dark, but recovering from the streaming Stop takes longer and drops every link.
- **Severity:** Med. **Seen.**

### ER-13 · Confirmations: Enter picks the destructive choice, and Undo is promised in only one place
- **Meets:** The shared confirm dialog makes its danger button the default, so Enter removes a laser or deletes a group. Only Delete Show says "Undo brings it back". Remove Projector, Delete group and Clear Cell are undoable too, but say nothing about it. Delete Vibe and Clear Cell (the Delete key) don't ask; they are undoable, and Undo gives no feedback (ER-1).
- **Code:** `dialogs/confirm.clj:91-96`; `handlers/shows.clj:490-492`; `handlers/projector.clj:685-687`; `handlers/vibes.clj:142-150`; `handlers/grid.clj:198-208`.
- **Why:** The confirmations are placed sensibly but worded unevenly. The programmer can't tell which deletions are final.
- **Severity:** Med. **Code.**

### ER-14 · A read-only rig window quits without a word about its rig changes
- **Meets:** With the rig open in another window, an amber banner on the Projectors tab says "Changes here aren't saved". On Exit, safety-zone edits made in this window are dropped without a question.
- **Code:** `rig_file_status.clj:16-18`; `menu.clj:50-66` (the rig guards need `:write-failed` or a writable file).
- **Severity:** Low. **Code.**

### ER-15 · Help → Save State Debug seems to do nothing in a packaged app
- **Meets:** It writes to `./debug-output` relative to the working directory, and reports the path only to the log. A throw from the handler is swallowed by the agent (`app.clj:96-102`).
- **Code:** `menu.clj:612-619`; `state/core.clj:355-379`.
- **Severity:** Low. **Inferred.**

### ER-16 · Hex colours in the error views
- **Code:** `rig_file_status.clj:65` (`#1E1E1E`); `rig_report.clj:151` (`#C8C8C8`); `midi_settings.clj:25-26`.
- **Severity:** Low. **Code.** **Prior:** 01 F23, still open in these files.

## 4. What works well (keep these)

- **Saves can't damage the last good file.** Each save is staged, read back, then moved into place in one step. It is also dry-run through Open first, so a show this build couldn't reopen is never written. The project counts as saved only after the write succeeds (`persistent.clj:443-486`; `menu.clj:282-307`; `handlers/files.clj:12-26`). 02 #1 and #7 are fixed.
- **The unsaved-changes guard.** It covers New, Open, Exit and closing the window, and names the action it would take ("…before creating a new project?"). Save is the default button, and the parked action continues only after a successful write. Requests that arrive meanwhile wait their turn (`menu.clj:26-40`; `dialogs/unsaved-confirm.png`). H11, ⌘Q on a real Mac, is still owed.
- **The rig file's care**, which is the model to copy for projects (ER-5, ER-6):
  - it writes itself half a second after a change and keeps a `.bak`;
  - an unreadable file is set aside, and the message names it;
  - "Rig not saved: no permission to write rig.edn" comes with Retry;
  - Exit asks "Your last rig changes couldn't be saved… They include safety zones and calibration" (`rig_store.clj:61-181`; `rig_file_status.clj`; `unsaved_confirm.clj:30-69`).
- **The rig report on Open.** Each mismatch gets its own row with a fix ("Pin it to…", "Send it to All", "Import 2 new lasers…"), it states "Your rig's safety zones and calibration are kept", and "What doesn't fit (n)" reopens it later (`dialogs/rig-report-on-open.png`; `rig_report.clj`).
- **Safety questions** when an edit, Undo, Redo, a Copy or a show's setup would widen a live laser's zone ("Allow light in a larger area?", `safety_guard.clj`; `handlers/history.clj:146-173`). ER-1 is the gap in this guard.
- **Named undo steps** in the Edit menu ("Undo Remove Projector", `title_bar.clj:110-124`; `handlers/history.clj:242-356`), 50 deep. Clear Cell undoes the cue's triggers and vibe slots with it.
- **The fit guard tells the truth and leads somewhere.** The LOW FPS chip opens the laser; a cue shows ⚠ with a tooltip ("Too heavy for Laser C: about 12 fps…"); the editor's line gives advice (`load_warning.clj`; `toolbar.clj:259-275`).
- **Sentences written for people:** Pro DJ Link (`input/djlink.clj:69-91`), rekordbox read errors that stay in the import dialog (`rekordbox_import.clj:66`; `rekordbox/xml.clj:141-150`), and the show lock's refusals, said on the status bar *and* under the switch (`show_lock.clj:222-227`).
- **It fails dark and heals itself:**
  - a safety-stage failure reads "Safety error: output off";
  - engines retry their opens (`streaming_engine.clj:690-754`), so a laser that comes back resumes without a click;
  - shutdown hooks send close packets and write the pending rig (`app.clj:243,247`);
  - BLACKOUT and Stop sit outside the effect chain (`multi_engine.clj:206-211`).
- **The output log doesn't flood:** each error key logs at most once every 10 s (`output_errors.clj`). 04 #16's 60-lines-a-second flood is fixed.

## 5. Features that most need a better UX

**1. A persistent problems surface: "what's wrong now, and what to do" (ER-3, ER-4, ER-5, ER-9, ER-10, ER-11)**
- *Problem:* Failures live in four places: a 6-s notice, a tooltip, a card and a Settings line. None of them stays until the problem is gone, and most don't say what to do. On the Grid and Perform tabs, a failing laser is a small red word (ER-3). The Open, Save, scan and rig-recovery reasons vanish (ER-5).
- *Sketch:*
  - A problems chip beside the streaming status, "⚠ 2 problems", grey when there are none, amber or red by worst level. A click opens a short list.
  - Each row has a sentence, when it started, and a fix button: "Balcony: can't find balcony-laser.invalid on the network · [Edit host] [Turn off]"; "friday.zip isn't a Laser Show project (not a zip file) · [Show in folder]"; "MIDI: Launchpad stopped sending · [Reconnect]".
  - Live conditions (a laser in error, Link lost, rig not saved) clear themselves when they recover. One-off failures stay until dismissed.
  - Perform shows a DEGRADED band (the design language's "status band") while any laser is failing.
  - Stopped becomes grey.
  - Exception-to-sentence mapping lives in the view.
- *Size:* M. *Tier:* 1. It touches views, session UI state (`[:ui :problems]`, never saved or undone), `h/show-notice` and the subs. It touches no saved file, wire format or safety stage, but it spans many handlers, so a brief, not Tier 0.
- *Related:* P6; live-performance-ux design language §2 (status band, honest tiles); design A's honest laser strip.

**2. Undo you can see, that never switches light on by itself (ER-1, ER-13)**
- *Problem:* One undo stack covers the show and the rig. It can turn a laser on, bring back an enabled laser, or untag audience scanning, without a question. It says nothing on screen, whichever tab you are on.
- *Sketch:*
  - Each Undo and Redo shows a brief line where the eye is (the status bar's notice slot, or a toast): "Undid: Turn Stage Left On or Off (Projectors) · Redo".
  - A rig step that would make a laser output when it isn't (On, a removed laser restored, Exclude from All cleared, Scans the audience removed) either asks first, as zone growth does, or restores the laser *off*.
  - Confirm dialogs say "Undo brings it back" wherever that is true, and make Cancel the default for danger.
- *Size:* S–M. *Tier:* 2, because it changes what may light (safety); needs owner's yes.
- *Related:* zones D-28 (`safety_guard.clj`); SHOW LOCK (V-plan).

**3. Honest laser link status (ER-2, ER-3)**
- *Problem:* "Streaming" means the OS took the packet. A laser that is off or unplugged can look healthy.
- *Sketch:*
  - Every 0.5 s each IDN engine sends one channel message with an acknowledge request (0x41) and reads the 0x47 reply.
  - Cards say "Answering · 60 fps" or "No answer for 3 s: check its power and cable". The thumbnail caption becomes "Sent" or "Confirmed".
  - Drivers without replies keep today's text, honestly labelled "Sent".
- *Size:* M. *Tier:* 2: the IDN wire format and the driver send lifecycle, needing a reference DAC (H1).
- *Related:* 04 MR5 (acknowledge step), H1 step 1, P6.

**4. Work you can't lose (ER-6, ER-5)**
- *Problem:* The show has no autosave or recovery, and the app always opens the starter project. Save failures don't say why.
- *Sketch:*
  - A recovery copy is written a few seconds after each unsaved change, beside the projects with the same atomic `write-project!`. At start, the app offers: "Recover unsaved changes to friday.zip from 22:14? [Recover] [Discard]".
  - File → Open Recent, and an option to reopen the last project.
  - The status bar shows "Not saved" while a new show has changes, and "Saved 14:02" otherwise (`[:project :last-saved]` is already there).
  - Save and Open notices carry the reason, reusing `rig-store/reason`.
- *Size:* M. *Tier:* 1 if the recovery file reuses `project-files`, `write-project!` and `read-project` unchanged and adds nothing to the zip. Tier 2 if it adds a key or a format version (02 M3 step 2, still open).
- *Related:* rig autosave (`rig_store.clj`, `rig_autosave.clj`).

**5. "Same laser, new address" (ER-7, ER-10)**
- *Problem:* A device with no unit id that changes address becomes a new laser with the full area. The obvious fix throws the old safety zone away.
- *Sketch:*
  - When a scan finds a new no-unit-id output while an old card is "Not found", the new card says "Is this Stage Left at a new address? [Move Stage Left here]". That moves the host and port, keeps the zone, calibration, groups and place, and removes the duplicate.
  - The Remove dialog names "its safety zone and N blocked areas" and says Undo brings them back.
  - A scan that finds nothing says what to check.
- *Size:* S–M. *Tier:* 2: it decides which safety zone applies to a physical laser.
- *Related:* P-6, 08 R-4 (`08-rig-setup-ux-future.md:268`), design E's venue matcher.

## 6. Quick wins (Tier 0)

- Make the toolbar's error status a link to the first failing laser with `:ui/reveal-projector`, as the LOW FPS chip does (`toolbar.clj:292-297`, `:259-275`).
- Show Perform's NO OUTPUT banner for `:error` when no wanted output streams ("NO OUTPUT: 0 of 4 lasers streaming, see Projectors"), and an amber "1 laser failing" otherwise (`subs.clj:2928-2931`).
- Grey, not red, for `:stopped` (`toolbar.clj:240-243`).
- Card error text in words for the common network exceptions: UnknownHost → "Can't find <host>"; NoRouteToHost or "Host is down" → "Can't reach <host>: check cable and power" (`rig_strip.clj:83`). Say "Host" rather than "IP" for a name (`routing/rig.clj:206`).
- Don't let an `:error` or `:warning` notice shrink first: give it `:min-width :use-pref-size`, and let "Playing" give way (`status_bar.clj:77-83`, `:114-117`).
- Show "Not saved" when the project is dirty and has no file, and "Saved HH:mm" from `:last-saved` (`status_bar.clj:235-253`).
- Remove dialog: "Its safety zone, blocked areas and calibration go too. Undo brings it back." (`handlers/projector.clj:686`).
- Make Cancel the default button of `:danger?` confirms (`dialogs/confirm.clj:85-96`).
- A scan that finds nothing gets a notice and a header line with what to check (`handlers/projector.clj:270-273`; `rig_strip.clj:112`).
- A notice when Carabiner drops while Link was enabled (`handlers/timing.clj:400-402`).
- Rename the streaming button "Stop output" or "Stop streaming" so it differs from the blackout Stop (`toolbar.clj:307`).
- Replace the hex colours with `css` accessors (`rig_file_status.clj:65`; `rig_report.clj:151`; `midi_settings.clj:25-26`).
- Save State Debug: write under `~/LaserShowProjects`, and give the path or the error in a notice (`menu.clj:612-619`; `state/core.clj:355`).
- Disable Edit → Clear Cell when no cell is selected (`title_bar.clj:141-144`).
- Tier 0/1: carry the reason into "Could not open/save X", reusing `rig-store/reason` (`menu.clj:276-280`, `:309-315`; `persistent.clj:412-425`, `:443-486`; `events/core.clj:343-369`).
- Tier 0/1: a rolling file log under `~/LaserShowProjects/logs` (`resources/logback.xml`) and Help → Open Log Folder.

## 7. Screens not captured

- **Perform while lasers fail.** Stream with one bad host, then with every host bad. This confirms the missing NO OUTPUT banner (ER-3).
- **A scan that finds nothing, and a failed scan.** Projectors → Scan with no DAC on the LAN (ER-10).
- **The rig file line and banners.** "Rig saved 14:02", "Rig not saved: … Retry", the locked and newer banners. Test mode has no `[:rig-file :path]`; give `start-test!` a temp rig path, then make the folder read-only.
- **The "Rig not saved" Exit question.** `:reason :rig` in the unsaved dialog, after the above.
- **The startup notice for a recovered or reset rig.** Put a corrupt `rig.edn` in the temp rig path before `start-test!`.
- **A save that fails.** Save As into a read-only folder.
- **The Edit menu with a rig step on top.** For example, after turning Stage Left off: "Undo Turn Projector On or Off". Then ⌘Z on the Grid tab (ER-1).
- **The confirm dialogs.** Remove projector (Stage Left), Delete group, Delete show.
- **The safety question from an Undo.** Shrink a live laser's zone, then press ⌘Z.
- **A card with "Safety error: output off"**, and one with "Driver not installed".
- **Settings → Add-ons with a failed add-on.** A bad jar in the add-ons folder.
- **Settings → MIDI after a device is connected and then removed.**
- **Any notice's hover tooltip**, and the toolbar error tooltip.

## 8. Questions for the owner

1. Should Undo and Redo be able to make a laser output again (On, a removed laser restored, Exclude from All or Scans the audience undone)? Options: ask first, restore it off, or give the rig its own undo (ER-1).
2. Should an Intensity or Blackout effect that throws fail dark, rather than be skipped as row 16 decided (ER-8)?
3. Is a project recovery file wanted, and should the app reopen the last project at start (ER-6)?
4. Which IDN DACs do you use, and do they answer the IDN-RT acknowledge (0x41)? That decides whether cards can say "answering" (ER-2, H1).
5. For a device with no unit id, may a scan offer "same laser, new address" and move its safety zone across (ER-7)?
6. Should failures persist in a problems list until they are resolved, rather than as a 6-s notice? Is a log file under `~/LaserShowProjects/logs` acceptable (ER-5)?
7. The OSC port and address mappings live under `[:backend]` and aren't saved (`state/domains.clj:568-573`), so the port resets to 9000 at every start. Is that intended? And should a project carry a format version (02 M3 step 2), so an older build can say "made with a newer version", as the rig file does?
