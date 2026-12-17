# UX review 01: First run and learnability
**Status:** Review (2026-12-03)   **Last verified against:** 426648c2

## 1. Summary

If the startup scan finds Sam's laser, he can get a first beam in five clicks, and the starter grid, the hint lines and the empty-state text help him along. Wherever that path can fail, though, the app either stays silent or says the wrong thing. A scan that finds nothing says nothing. A laser that may never receive a packet shows a green "Streaming". On the Grid, a cue "plays" with the lasers off, and the ▶ button starts nothing. The first beam also goes out across the laser's whole range with no word about the safety zone, which is the one Critical finding. Making a cue is done blind (the editor has no preview), motion takes synth vocabulary, the saved show isn't reopened at launch, and Help → Documentation opens developer docs. The features most worth redesigning are a "connect a laser" setup flow, honest output state on every tab, and a cue editor that shows the cue being edited.

## 2. Persona and method

**Sam** is a lighting hobbyist who has just installed the app. He has one IDN laser on the home network, has only ever used a DMX controller, and has read no docs. He thinks in terms of "output on" and "blackout", and judges "did it work?" by the screen and the laser.

**Journeys walked** (from the starter state, the code and the screenshots):

| Journey | Best case | Where Sam gets stuck |
|---|---|---|
| (a) Make sense of the window | n/a | 8 tabs and 9 toolbar controls, none with a tooltip that explains it; ▶ versus Stream; four "No Preview" panes; "Not streaming" in error red at launch; Perform's pads say "Right-click to learn a control" (P1, still open: `vibe_pads.clj:143`) |
| (b) First light | 5 clicks: Projectors tab, On, Stream, Grid tab, a cell (the startup scan found the laser) | an empty scan is silent; a laser on another interface or address range gets no help; a wrong address can show green; no safety step (FR-1, FR-2, FR-3) |
| (c) A red circle that spins, then resize it | about 12 actions: double-click B1, Circle, colour (2), Rotation, ∿ Modulate, type → Sawtooth (2), name (3), Close, click B1. Resize: double-click, drag Radius | no picture in the editor; "Modulate" and "Sawtooth"; the name is lost unless he presses Enter (FR-7, FR-8, FR-9) |
| (d) Save, quit, reopen | Save As (2 steps); on reopen, File → Open and pick the zip (3 steps, at every launch) | the starter grid at launch, no Open Recent, the lasers come back but the cues don't (FR-5) |
| (e) Find help | Help → Documentation (2) | a GitHub folder of developer docs; no in-app guide; no version in About (FR-6) |

**Screenshots read:**
- `first-run/` (all 13): grid, vibes, perform, shows, effects, projectors, zones, settings, and the five menus
- `populated/grid.png`
- `small-1280x800/grid.png` and `projectors-selected.png`
- `dialogs/`: add-projector-manual, cue-chain-editor, cue-chain-editor-effects, about, unsaved-confirm
- `menus/`: grid-cell-filled, grid-cell-empty
- `extra/`: projectors-laser-error, grid-with-one-laser-erroring, open-broken-project, preview-pane-target-picker-inline, projectors-selected-full-inspector

**Notes on the captures:**
- They come from test mode. There is no scan and no rig file, and in first-run the show clock is off.
- They come from dev mode. The Reload menu items, the frame times and µs/frame are dev-only (`title_bar.clj:219`, `status_bar.clj:274`, `preview.clj:575`).
- INDEX.md says the first run has "no vibes". In fact `first-run/vibes.png` and `perform.png` show the two starter vibes, Shapes and Lines (`state/templates.clj:64-83`).

**Code read:**
- Starter content and lifecycle: `state/templates.clj`, `app.clj`
- Main window: `views/root.clj`, `toolbar.clj`, `status_bar.clj`, `components/title_bar.clj`, `tabs.clj`, `grid_tab.clj`, `grid_cell.clj`, `preview.clj`
- Projectors: `rig_strip.clj`, `rig_file_status.clj`, `safety_editor.clj`, `tabs/projectors.clj`
- Dialogs and editing: `dialogs/add_projector_manual.clj`, `cue_chain_editor.clj`, `about.clj`, `unsaved_confirm.clj`, `inline_edit.clj`, `modulator_param_control.clj`
- Handlers: `events/handlers/{menu,projector,connection,output_sync,timing,grid,cue_chain}.clj`
- Discovery, output and rendering: `output/discovery.clj`, `idn/driver.clj`, `idn/hello.clj`, `services/show_clock.clj`, `frame_service.clj`
- Safety and routing: `animation/safety.clj`, `routing/rig.clj`
- Docs: QUICKSTART.md, README.md, `docs/` (its file list)
- Prior work: `plans/2026-11-21-live-performance-ux/@5257d6b5` (README, 00-pain-points, r01, r04 §6), `2026-11-19-zones-needs/08-rig-setup-ux-future.md`, `2026-11-07-improvement-review/01-views-ui.md`

## 3. Findings

**FR-1. Sam's first light goes out across the laser's whole range, and nothing on the way to it mentions the safety zone**
- **What Sam meets:** the happy path is Projectors → tick On (or Add Manual…, which starts On) → Stream → click a cell. Row A offers "beam fan" and "horizontal line", which are beams (`first-run/grid.png`). Nothing on that path mentions the safety zone:
  - The Add Projector dialog asks only for Type, Name, Host and Port (`dialogs/add-projector-manual.png`).
  - The strip says "No lasers yet: Scan finds them…", then "Tick On on a card to send it output."
  - The SAFETY ZONE section sits in the inspector's third column: a green square, "Limit x -1.00 to 1.00 y -1.00 to 1.00", and no sentence saying what it is (`extra/projectors-selected-full-inspector.png`).
- **Code:**
  - The default zone is "the whole range, nothing blocked" (`animation/safety.clj:19-21`).
  - A manual add starts On (`handlers/projector.clj:389`). While Stream is on, the output-sync middleware starts its engine at once (`handlers/output_sync.clj:4-10`), so whatever is playing reaches the new laser immediately.
  - Neither On (`projector.clj:545-554`) nor Stream (`handlers/connection.clj:15-20`) asks anything.
  - The safety section is a title and a canvas, with no explanation (`safety_editor.clj:299-305`). The strip's texts are at `rig_strip.clj:112-113`.
- **Why it matters:** Sam doesn't know that a beam at eye height is the hazard. The safety stage clips well to whatever zone the user draws, but the default zone covers everything, and the first-run path never sends him to draw one. QUICKSTART step 3 tells him to draw it; the app doesn't.
- **Severity:** Critical · seen + code · Prior: P8 (the safety zone is visible only in the inspector; still open), R-24 (a pre-show check for "outputs with no safety zone"; not built). Changing the default zone, or keeping a new laser dark until its zone has been looked at, **needs the owner's yes**. A step that only adds information is free.

**FR-2. Scan doesn't say what it found, and a laser on another network is a dead end**
- **What Sam meets:**
  - The app scans at launch without saying so.
  - Scan becomes "Scanning..." and then goes back to "Scan". If nothing answered, the strip still reads "No lasers yet: Scan finds them, or add one with Add Manual...", the same words as before the scan (`first-run/projectors.png`).
  - A laser that was found shows up as an Off card on the sixth tab, while the window opens on the Grid, which says nothing.
- **Code:**
  - Startup scan: `app.clj:276-278`.
  - The result handler only posts a notice for warnings, moved lasers or duplicate unit ids (`handlers/projector.clj:270-273`, `routing/rig.clj:706-719`). It never says "found 2" or "found none".
  - `[:rig-ui :scanned?]` is set (`projector.clj:267`), but the header text never reads it (`rig_strip.clj:105-114`).
  - IDN discovery broadcasts only to `[:projector-ui :broadcast-address]`, which defaults to "255.255.255.255" (`state/domains.clj:412`, `projector.clj:122`, `output/discovery.clj:62-80`), and no view lets anyone change it. `discovery.clj:184-186` already works out a broadcast address for each network interface, but only add-on drivers get that list.
- **Why it matters:** Sam can't tell "didn't scan" from "scanned, found nothing", and gets no hint about the usual causes: the laser is on the cable while the laptop talks over Wi-Fi, or it has a fixed address on another range (192.168.0.x versus 192.168.1.x). *Inferred:* a limited broadcast may leave by one interface only, and a firewall prompt answered "Deny" also gives an empty, silent scan.
- **Severity:** High · code (+ inferred OS behaviour) · Prior: P-11 (08: "The broadcast address has no UI"; still open), R-18 (a network field; not built).

**FR-3. "Streaming" can stay green for a laser that receives nothing, and the errors read as Java exceptions**
- **What Sam meets:**
  - Take an address the computer sends elsewhere: a typo, or a laser that keeps a factory address on another range. Stream turns the toolbar green ("Streaming to 1 of 1"), the card reads "Streaming · 60 fps" with a "Driver frame" thumbnail, and the laser stays dark.
  - A host that doesn't resolve shows "Error: java.net.UnknownHostException: …" in red on the card (`extra/projectors-laser-error.png`).
  - On the Grid, the only sign is the toolbar's "Streaming to 3 of 4 · 1 error", and the reason is in its tooltip only (`extra/grid-with-one-laser-erroring.png`).
- **Code:**
  - The IDN driver's open makes a UDP socket and nothing else (`idn/driver.clj:49-65`), and frames go out fire-and-forget (`:201-233`). The thumbnail's tooltip itself admits "Device delivery is not reported" (`preview.clj:225-227`).
  - An IDN-Hello ping that waits for a reply already exists, `idn.hello/ping-device` (`idn/hello.clj:520-533`), but no view calls it.
  - Raw error text: `rig_strip.clj:83`.
  - The toolbar keeps errors in a tooltip and links to the Projectors tab only when no laser is enabled (`toolbar.clj:292-304`), even though an event that opens a laser's card exists: `:ui/reveal-projector`, used by the low-fps chip (`toolbar.clj:275`).
  - The Add dialog says "Host:", gives an example address, and doesn't say where to find the real one (`add_projector_manual.clj:47-54`, `:101-104`).
- **Why it matters:** for a first-time user the screen is the only judge of "did it work?", and here it says yes when the answer may be no. Sam will blame the laser, the cable or himself.
- **Severity:** High · seen (raw error) + code + inferred (green comes from UDP sends not failing; on the same range some systems report "Host is down" instead, which also shows as raw text) · Prior: P6, P-9 (status dots only come from streaming; still open).

**FR-4. On the Grid, a cue "plays" with the lasers off, ▶ starts nothing, and two buttons are labelled Stop**
- **What Sam meets:**
  - Clicking "circle" before Stream draws the circle in the Master pane and shows "Playing: A1 circle" in the status bar, while the laser is dark. The only clue is "Not streaming" beside a small red bar at the top right (`first-run/grid.png` for the toolbar).
  - ▶ comes first in the toolbar. With nothing held, a click only turns it into a green ■.
  - With both on, the toolbar has a green ■ (blackout, keeps the cues) at one end and a "Stop" button (stops streaming) at the other (`populated/grid.png`).
- **Code:**
  - The preview is drawn from every running cue, whether or not anything streams (`services/show_clock.clj:310-324`).
  - "NO OUTPUT: press Stream" exists only on Perform, and only after vibe mode has played (`subs.clj:2920-2931`, `tabs/perform.clj:38-50`).
  - Play only sets `[:playback :playing?]` (`handlers/timing.clj:78-83`), which a cell click sets anyway (`animation/cue_timing.clj:350`, `handlers/grid.clj:91-120`). Its tooltip just says "Play" unless cues are held (`toolbar.clj:53-56`).
  - The Stream button reads "Stop" while streaming and has no tooltip (`toolbar.clj:305-315`).
  - "Not streaming" uses the error red (`toolbar.clj:240-243`, `css/layout.clj:56-63`).
- **Why it matters:** Sam's DMX words are "output on" and "blackout". Here the labels don't match those ideas, the first button is a decoy, and the preview looks like success.
- **Severity:** High · seen + code · Prior: P6 (partly fixed: Perform has its banner, the Grid has none).

**FR-5. Reopening the app shows the starter grid, not the saved show**
- **What Sam meets:**
  - Save is greyed out on a fresh project (`first-run/menu-file.png`), so he uses Save As, which opens a chooser in `~/LaserShowProjects` with the name `project-2026-12-03-140509.zip`.
  - When he quits and reopens, row A of shapes is back, his laser card is back on Projectors, and his cues are gone until File → Open.
- **Code:**
  - `start!` always builds "a fresh starter document on this machine's rig" (`app.clj:236-237`). No recent-files code exists in `src/`.
  - Save is disabled while the project is clean (`title_bar.clj:77-81`), although Save with no file already falls through to Save As (`handlers/menu.clj:341-347`).
  - The default file name is a timestamp (`state/persistent.clj:488-499`), and the window title shows the full path (`subs.clj:584-586`).
  - The only mention of the rig file is a muted line on the Projectors tab, "Rig saves automatically" or "Rig saved 14:02", with the path in a tooltip (`rig_file_status.clj:33-39`, `:87`).
- **Why it matters:** half his work comes back (lasers, safety zones) and half doesn't (cues), which reads as lost work. Getting it back costs 3–4 steps at every launch.
- **Severity:** High · code · Prior: R-21 (rig profiles with "Recent venues"; not built).

**FR-6. Help → Documentation opens the developer docs**
- **What Sam meets:** Help lists Documentation, About, IDN Stream Logging, Zone Routing Debug and Save State Debug… (`first-run/menu-help.png`; the Reload items there are dev-mode only). Documentation, and About's button of the same name, open GitHub's `docs/` folder. About shows no version (`dialogs/about.png`).
- **Code:**
  - `documentation-url` is `…/tree/master/docs` (`handlers/menu.clj:563-570`). That folder holds CLJFX_STATE_MANAGEMENT, STALE_CLOSURES, CSS_COLOR_SYSTEM, PROFILING, OUTPUT_DRIVERS, two IDN spec PDFs and the setup guides. The user guide is README's "A Tour of the App".
  - About has no version (`dialogs/about.clj:24-37`), though the jar carries one (`build.clj:97`).
  - The tabs have no tooltips (`tabs.clj:33-44`).
  - The debug toggles show in every build (`title_bar.clj:207-215`, `:230-234`).
- **Why it matters:** it's Sam's only route to help, and it ends in a list of files for developers.
- **Severity:** High (the fix is tiny) · seen + code · Prior: 01 F20 (partly fixed: Reload App Code is dev-only now, `title_bar.clj:219`).

**FR-7. The cue editor can't show the cue it edits**
- **What Sam meets:** Edit Cue… opens a large window with the chain list, the preset buttons, the sliders and the effect bank (`dialogs/cue-chain-editor-effects.png`). There is no picture of the cue and no play button. The footer has Target, Pattern, Trigger, ⚡ Triggers…, New Show from Cue and Close. At 1120 × 760 it covers most of the default 1200 × 800 main window, preview included.
- **Code:** `cue_chain_editor.clj:302-306` (size), `:416-468` (footer), `:474-484` (minimum 960 × 640). The namespace uses no preview component (`:15-31`).
- **Why it matters:** "a red circle that spins" becomes trial and error: move a slider, move the window, click the cell, look, come back. For Sam, this is the core creative loop.
- **Severity:** High · seen + code · Prior: none found (B's audition is for vibes, `B-now-next.md:40`).

**FR-8. "Spin" means Rotation, then ∿ Modulate, then Sawtooth**
- **What Sam meets:**
  - Adding Rotation from the Shape bank gives a fixed angle dial.
  - "∿ Modulate" starts a Sine between −360° and 360°, so the shape swings back and forth.
  - Spinning one way needs Sawtooth, picked from 17 types (Sine, Triangle, Sawtooth, Square, Random, Decay, Envelope, Step, Energy, Position X…).
- **Code:** Rotation's one parameter is a fixed angle (`animation/effects/shape.clj:183-198`). The toggle (`modulator_param_control.clj:445`) builds a `:sine` using the parameter's bounds (`handlers/modulator.clj:61`, `animation/modulator_defs.clj:15-37`). The type list: `modulator_param_control.clj:75-86`.
- **Why it matters:** motion is what makes a laser look like a show, and the words for it are synth jargon.
- **Severity:** Med · code (not captured) · Prior: P7 (still open).

**FR-9. Renaming a cue takes a double-click, and clicking anywhere else throws the new name away**
- **What Sam meets / code:**
  - The header label reacts only to a double-click, and nothing hints at it (`inline_edit.clj:73-89`).
  - The field commits on Enter only and cancels when it loses focus (`inline_edit.clj:24`, `:33-38`, `:43-46`).
  - So if he types "Red spin" and clicks Close or the Circle item, the name is gone and the cell still says "circle".
- **Severity:** Med · code.

**FR-10. Toolbar words a newcomer can't decode**
- **What Sam meets:** "Trigger: Default", a ⟳ button, an unlabelled Ableton logo, and "Not streaming" in red (`first-run/grid.png`).
- **Code:**
  - The Trigger combo has no tooltip; its meaning is written only in a docstring (`toolbar.clj:76-103`).
  - ⟳'s tooltip just says "Retrigger", and the button is never disabled (`:59-63`).
  - The Link button shows only an icon. Its tooltip, "Carabiner not connected — click to connect" (`:209-227`), names a tool Sam doesn't have, and clicking it ends in "Could not connect to Carabiner" (`handlers/timing.clj:400-401`).
- **Severity:** Med · seen + code · Prior: P7.

**FR-11. Three of the four default preview panes stay "No Preview" while a starter cue plays**
- **What Sam meets:**
  - At launch there are four "No Preview" panes (`first-run/grid.png`).
  - When he clicks circle, even with a laser on, Master shows it and Left, Right and Center still say "No Preview".
  - The ▾ picker opens inside the pane and pushes the lower row off the bottom (`extra/preview-pane-target-picker-inline.png`).
- **Code:**
  - The default panes are Master, `:auto/left`, `:auto/right` and `:auto/center` (`state/domains.clj:293-298`).
  - A group's pane shows only cues aimed at that group (`preview.clj:148-161`, `services/frame_service.clj:538-557`). The starter cues aim at All (`templates.clj:31-40`), so those three panes stay empty.
  - The message is always "No Preview" (`preview.clj:173`). The picker: `preview.clj:406-409`.
- **Why it matters:** the preview is Sam's second "did it work?" signal, and three of its four panes say no.
- **Severity:** Med · seen + code · Prior: P6 (still open).

**FR-12. Results and errors appear as 6-second notices at the bottom left**
- **What Sam meets:** opening a file that isn't a project shows "Could not open …" at the far bottom left, cut to "Could no…" at 1280 × 800, and then it vanishes (`extra/open-broken-project.png`; dev mode, where the frame times also take room).
- **Code:** every notice clears after 6 s (`events/helpers.clj:69-87`) and sits at the left of the bar (`status_bar.clj:61-84`, `:271-276`). Scan failures (`projector.clj:285-288`) and open or save failures (`menu.clj:276-280`, `:309-315`) all end up there.
- **Severity:** Med · seen + code.

**FR-13. The empty Projectors and Zone Groups tabs are busy with things that don't apply yet**
- **What Sam meets:**
  - Projectors (`first-run/projectors.png`) shows ◀ ▶ with no cards, a padlocked list of six groups cut off at "Even", "Middle laser: Split between Left and Right · Used with 3, 5, 7… lasers", "Split width 75 %", and "Click a card to set it up" when there are no cards.
  - Zone Groups (`first-run/zones.png`) opens with orange warnings: "Lane 1 (Left) has no projector: zone A goes nowhere."
- **Code:** `rig_strip.clj:587-602`, `tabs/projectors.clj:766-773`, `routing/zone_maps.clj:280-281`.
- **Severity:** Low · seen + code · Prior: P4, P7 (still open).

## 4. What works well (keep these)

- **Something to click at once.** The starter content (eight shapes, two vibes, the Master cell; `templates.clj:19-40`, `:64-83`, `:98-103`) means the Grid and the Perform pads play straight away, with the mouse.
- **The Grid's hint line,** "Click: play or stop · Double-click or right-click: edit · Drag: move" (`tabs/grid.clj:34`), and short context menus that show their shortcuts (`menus/grid-cell-*.png`).
- **Empty states that name the next step:**
  - the Projectors strip (`rig_strip.clj:112-113`)
  - Effects (`tabs/effects.clj:27`) and Shows (`show_table.clj:669`)
  - the cue editor's "No presets / Add from bank →" (`cue_chain_editor.clj:348`)
  - the test pattern's "Turn on Stream to see it on the laser" (`tabs/projectors.clj:593-604`)
  - the Vibes checklist (`vibes/library.clj:695-700`)
- **The "Projectors…" link** that appears when Stream is on and no laser is enabled (`toolbar.clj:298-304`).
- **New items get selected.** Adding a preset or an effect selects it, so its sliders appear at once (`handlers/cue_chain.clj:84-128`), and a cue with one item opens with that item selected (`:75-77`).
- **Safety guards that already exist:**
  - Scanned lasers start Off (`projector.clj:172-188`).
  - Widening a live laser's zone asks first (`projector.clj:800-808`).
  - The test pattern draws the safety outline at no more than 50 % (`tabs/projectors.clj:573-577`).
- **Nothing is dropped unasked.** New, Open and Exit ask before dropping unsaved changes (`menu.clj:169-397`), and Undo names each edit (`handlers/history.clj:242-310`).
- **The rig lives apart from the show and saves itself,** so New and Open never lose lasers or safety zones.
- **Add Projector** stays disabled until a host has been typed (`add_projector_manual.clj:147-153`).

## 5. Features that most need a better UX

**1. Connect a laser and get first light (FR-1, FR-2, FR-3, FR-13)**
- **Problem:** the path from install to a beam only works when the scan finds the laser on the same network. When it doesn't, every signal stays silent or green. On the happy path, the first light goes out across the laser's whole range before Sam has seen the safety zone. The pieces all exist (Scan, Add Manual, test pattern, safety editor, Identify), but nothing puts them in order or says what happened.
- **Sketch:** while the rig is empty, the Projectors tab shows a setup card, and the Grid shows a one-line banner, "No laser yet · Set one up". The card has four steps, each ticked when done and each skippable:
  1. **Find:** the scan result in words. Either "Found LaserCube 192.168.1.50 · Turn it on", or "No laser answered on Wi-Fi (192.168.1.x). Is it switched on? Plugged in by cable?", with **Scan every network** (using `discovery/broadcast-addresses`) and **Type its address**.
  2. **Check:** Add Manual's **Test** button, and each card, send an IDN-Hello ping (the existing `hello/ping-device`) and say "Answers (3 ms)" or "No answer at 10.0.0.5: this computer is on 192.168.1.x".
  3. **Draw where light may go:** opens the safety editor with the test pattern on (≤ 50 %).
  4. **Play:** turn on Stream, then "click a shape on the Grid".

  Card errors use plain words, with the raw text in the tooltip.
- **Size:** M–L.
- **Tier:** 2. It decides when a new laser may first emit (rule 5, safety; **needs the owner's yes** if it blocks streaming), and per-laser reachability is new driver status (rule 4). A first slice can be Tier 1: the scan result in words, plain error text, and Test as a NEW effect around `ping-device`.
- **Related:** P4, P8, P-11/R-18, R-24, design E (E2 rig walk), r04 §6 ("a resumable checklist with a wizard-style first run"), r01 §2.2 (Modulaser shows DAC health before you arm).

**2. Honest output state on every tab (FR-4, FR-10, FR-11, FR-12)**
- **Problem:** from the Grid, Sam can't tell "the cue plays" from "light leaves the laser". The preview draws cues with Stream off, ▶ starts nothing, "Stop" labels two different buttons, and "off" looks like an error. Faults arrive as 6-second notices or tooltips.
- **Sketch:**
  - **Output chip:** one chip at the right of the toolbar replaces "Not streaming" and the Stream button. It reads grey "Lasers off · Turn on", green "Lasers on · 1 of 1", or red "1 laser not answering ▸"; clicking the red one opens that laser's card through `:ui/reveal-projector`.
  - **Banner and panes:** while cues play and nothing streams, the Grid shows Perform's banner ("Playing, but the lasers are off · Turn on"), and each preview pane dims its drawing under "NOT SENT". A pane with nothing to show says why ("Nothing aimed at Left").
  - **Play and Stop:** ▶ stays, but is disabled with "Nothing to resume" until Stop holds cues, and Stop is labelled "Blackout".
- **Size:** M.
- **Tier:** 1 (views, subs and one handler; no saved file).
- **Related:** P6, 01-design-language "honest laser tiles" and the status band, design A step 1.

**3. A cue editor that shows what you're making (FR-7, FR-8, FR-9)**
- **Problem:** the editor has no picture and no play button, and it covers the main window, so every change is made blind. Motion needs a modulator type picked from 17 synth names, and a name that isn't confirmed with Enter is lost.
- **Sketch:**
  - A square preview at the top of the right column draws this cue alone at the current beat, with **▶ Play on lasers** next to it (the existing `:grid/trigger-cell`).
  - The effect bank gets a **Motion** row of one-click effects: Spin (Rotation + Sawtooth 0→360° over 4 beats), Pulse (Scale + Sine) and Colour cycle (Set Hue + Sawtooth). Each is an ordinary effect with a modulator Sam can open later.
  - The name is a plain field that commits on Enter or when it loses focus.
- **Size:** M (the preview needs one extra render of the edited cue per tick while the editor is open; cost unverified, so it needs a contact sheet).
- **Tier:** 1.
- **Related:** B-now-next.md (audition); README "Cue chain editor".

**4. Pick up where you left off (FR-5)**
- **Problem:** every launch opens the starter grid. The saved project only comes back through File → Open, and the app never says that the lasers and safety zones are kept apart from it. Sam reads this as lost work.
- **Sketch:**
  - Launch reopens the last project saved or opened. If that file is gone, the starter opens with a notice that says so.
  - File → **Open Recent ▸** lists five projects.
  - After the first save, a one-time line: "Saved cues, effects, vibes and shows to party.zip. Your lasers and safety zones save themselves."
  - Save works on a new project, and the title shows "party.zip".
- **Size:** M.
- **Tier:** 1 if the recent list lives in a NEW small file next to `rig.edn` that no show or rig reads; Tier 2 if it goes in `rig.edn` (a saved file). It touches `app/start!` (`app.clj:236-237`) and the unsaved-changes guard.
- **Related:** R-21.

**5. Help that teaches (FR-6, FR-10)**
- **Problem:** Help → Documentation opens a developer folder. The app's own words (the tabs, Trigger, ⟳, Link and Carabiner) have no tooltips that explain them, and About has no version.
- **Sketch:**
  - **Help → Getting Started** opens a small non-modal window with the five first-light steps; each step links to its tab (`:ui/set-active-tab`).
  - Documentation opens README#a-tour-of-the-app.
  - Each tab and toolbar control gets a one-line tooltip.
  - About shows the version and the projects folder.
  - The debug toggles move to a Help ▸ Diagnostics submenu.
- **Size:** S.
- **Tier:** 0 for the URL, version and tooltips; 1 for the Getting Started window.
- **Related:** r04 §6 ("empty states teach").

## 6. Quick wins (Tier 0)

- Point Documentation, in Help and in About, at README's "A Tour of the App": `handlers/menu.clj:563-564`.
- Show the version in About, read from the jar's Implementation-Version (`build.clj:97`): `dialogs/about.clj:24-37`.
- After a scan, say what it found ("Found 1 laser: tick On" / "No laser answered…") from `[:rig-ui :scanned?]`: `rig_strip.clj:105-114` (the key is set at `projector.clj:267`).
- Plain words for UnknownHostException and for "network unreachable", with the raw text kept in the tooltip: `rig_strip.clj:75-84`.
- Make the toolbar's error text a link to the failing laser (`:ui/reveal-projector`): `toolbar.clj:292-297`.
- A grey indicator for "Not streaming" instead of the error red: `toolbar.clj:240-243`, `css/layout.clj:56-63`.
- Tooltips on Stream, Trigger and ⟳ that say what each does: `toolbar.clj:59-63`, `:89-103`, `:305-315`.
- ▶'s tooltip with nothing held: "Nothing to resume. Click a cell to play it": `toolbar.clj:53-56`.
- A one-line tooltip on each tab, taken from its subtitle: `root.clj:88-97`, `tabs.clj:33-44`.
- Commit the cue name on focus loss, and add a "Double-click to rename" tooltip: `inline_edit.clj:33-38`, `:86-89`.
- Hide "Click a card to set it up" and the ◀ ▶ buttons while there are no cards: `tabs/projectors.clj:766-773`, `rig_strip.clj:587-601`.
- Keep Save enabled on a project with no file (it already falls through to Save As): `title_bar.clj:80`.
- Put the file name, not its full path, in the window title: `subs.clj:584-586`.
- Change "Host:" to "IP address:" and add "It's shown on the laser's screen or in its app": `add_projector_manual.clj:47-54`, `:101-104`.
- QUICKSTART says "Scan Network", but the button is "Scan": `QUICKSTART.md:45`.
- An empty preview pane says why ("Nothing playing" / "Nothing aimed at Left"): `preview.clj:163-181`.

## 7. Screens not captured

- **A scan that found nothing, and one that found a laser,** on Projectors and on the Grid right after: dispatch `:projectors/scan-network`, then `:projectors/scan-complete` with the same `:scan-id` and `:devices []` (or one fake-DAC device).
- **A failed scan's notice:** `:projectors/scan-failed` with the current `:scan-id`.
- **One laser at a valid but wrong address while streaming:** Add Manual with host 192.0.2.10 (a test-only address range, TEST-NET-1), then Stream on. Capture the card and the toolbar.
- **The Grid with A1 playing and Stream off,** at 1200 × 800 with the show clock started (`show-clock/start!`), and the toolbar after ▶ is pressed with nothing held.
- **The cue editor journey:** the editor opened on an empty cell (Create Cue), after clicking Circle, then after Rotation → ∿ Modulate, with its type list open.
- **The rename trap:** type a name in the editor header, click Close, then capture the cell.
- **Projectors with a rig file,** from `start!` rather than test mode, to see the "Rig saves automatically" line.
- **Help → Documentation's target page,** and the toolbar tooltips (Trigger, Link, Stream).
- **A relaunch after Save:** the starter grid with the rig kept.
- **A release build's Help menu and status bar** at 1280 × 800, to check whether "Could not open …" is still cut.

## 8. Questions for the owner

1. Should a laser whose safety zone nobody has looked at be allowed to stream? Options: a one-time warning per new laser, staying dark until the zone is confirmed, or as today. This **needs the owner's yes**.
2. Should Add Manual turn a laser On straight away, as it does today, or start it Off like a scanned one?
3. Is a first-time hobbyist with one laser someone the app should serve, or is it for people who already know laser software? The answer decides whether feature 1 is worth building.
4. At launch, should the app reopen the last project, or show a start page with recent projects?
5. May the app ping IDN lasers (IDN-Hello) to say "answers" or "no answer"? It adds a little traffic on the show network.
6. Should Scan broadcast on every network interface? It would find a laser on the cable as well as on Wi-Fi, but also other people's lasers on a shared network (P-11).
7. Is it acceptable to rename "Stream" (for example to "Lasers on"), given that README, QUICKSTART and the tests' wording use it?
