# Laser Show (i'm bad at naming things)

A Clojure desktop app for running laser shows on several projectors over the ILDA Digital Network (IDN). It has a launchpad-style grid of cues, an effects grid, zone groups and zone effects that move pictures between lasers, a timeline editor for shows synced to timecode (MIDI timecode, or SMPTE LTC from an audio input) or Pioneer CDJs, and a vibe mode for busking with five keys and two faders. Keyboard, MIDI, OSC and Ableton Link all work as inputs; gamepad support is in the app but doesn't start in this alpha's builds (see Known issues in [`INSTALL.md`](INSTALL.md)).

![The Grid tab: three cues playing, each laser's output in the preview](docs/images/grid.png)

## Laser safety

**Lasers can blind people and start fires.** This is alpha software. It is not a safety system and has no audience-scanning safety: it does not calculate exposure limits, detect a stopped or slow beam, or know where your scanners really point. Its safety zone clips only what it sends.

Use a projector with a hardware interlock, an emergency stop within reach, and scan-fail protection. Start at low power with a beam stop, and leave a margin around every zone. Stop streaming, E-STOP and BLACKOUT are software controls: if the app, the computer or the network stops, what the projector shows is up to the projector.

Never scan an audience unless you are qualified and it is legal where you are (in the US it needs an FDA variance). Provided without warranty (GPL-3.0 §15–16); you are responsible for how you use it.

## Table of Contents

- [Laser safety](#laser-safety)
- [Installation](#installation)
- [First light](#first-light)
- [A Tour of the App](#a-tour-of-the-app)
- [What You Can Build a Cue From](#what-you-can-build-a-cue-from)
- [Projectors, Zones and Safety](#projectors-zones-and-safety)
- [Output: IDN and Other Drivers](#output-idn-and-other-drivers)
- [Input System](#input-system)
- [Timeline Shows](#timeline-shows)
- [Rekordbox and CDJs](#rekordbox-and-cdjs)
- [Vibe Mode](#vibe-mode)
- [Saving Your Work](#saving-your-work)
- [Reporting a Problem](#reporting-a-problem)
- [Current Work](#current-work)
- [Non-Goals](#non-goals)
- [Future Possibilities](#future-possibilities)
- [License](#license)
- [Contributing](#contributing)

## Installation

Download the installer for your system (Windows, macOS or Linux, Java included) from the [releases page](https://github.com/zbear0808/laser-idn-project/releases), then follow [`INSTALL.md`](INSTALL.md): the steps past the unsigned-build warnings and the firewall, where your files are, how to uninstall, and the known issues in this alpha.

To run from source, or to work on the code, see [`QUICKSTART.md`](QUICKSTART.md).

## First light

From a fresh install to a beam, with the laser at low power and pointed somewhere safe (see [Laser safety](#laser-safety)):

1. Connect the computer and the laser's DAC to one network: the same switch, or a cable between them.
2. Open the **Projectors** tab and click **Scan**. Each laser output it finds becomes a card. Found nothing? Click **Add Manual...**, pick IDN and type the DAC's IP address (port 7255). The card then says **Answers · <its name>** or **No answer from <address>**; right-click it for **Check address** to ask again. **Answers, but …** says why a laser that answers may stay dark: a malfunction, not ready, set to refuse this app, or every connection in use. A broadcast or multicast address (such as `192.168.1.255`) works too, with a warning that never blocks: every unit that takes the packets draws this laser's picture, whatever that unit's own zone says.
3. Tick **On** on the card: a new laser comes in off.
4. Click **Stream** in the toolbar. Stream on checks each laser that is on, and a notice names any that didn't answer.
5. Click a cue on the **Grid**. Space stops the show, **BLACKOUT** (Esc) goes dark until you start something, **E-STOP** goes dark and stops every cue, and **Stop streaming** closes the streams.

**No laser yet?** Run [idn-mock-receiver](https://github.com/zbear0808/idn-mock-receiver) on the same computer: it answers IDN-Hello like a DAC and shows what each laser would get. Add it with **Add Manual...** → IDN, host `127.0.0.1` and the port it prints.

### If Scan finds nothing

The header's sentence says which of these to check:

- **The laser:** on, with its IDN output on, and on a network this computer is on. A laptop on Wi-Fi with the DAC on Ethernet is fine: Scan asks every network.
- **macOS:** if you didn't let the app find devices on your local network, turn Laser Show on in **System Settings → Privacy & Security → Local Network**, then Scan again.
- **Windows:** if you clicked Cancel on the firewall prompt, allow Laser Show on Private networks in **Windows Security → Firewall & network protection → Allow an app**.
- **Linux:** ufw and firewalld drop the answers to a broadcast; allow UDP from port 7255.
- **The address:** add the laser with **Add Manual...** by its IP. If it answers then, a firewall is dropping the scan's answers. If it says the address isn't on this computer's networks, put both on one network or fix the address.

## A Tour of the App

The main window has eight tabs: **Grid, Vibes, Perform, Shows, Effects, Projectors, Zone Groups** and **Settings**. The toolbar above them has Retrigger, the red **E-STOP** button and **BLACKOUT**, the trigger mode, the BPM field with a beat indicator, **TAP** tempo, the Ableton Link button, and **Stream**, which sends the show to the projectors that are on. Space stops the show and holds its cues until Space again, with the streams still open; **Stop streaming** (Stream, once on) closes every laser's stream. BLACKOUT (Esc) and E-STOP go dark at once and keep the streams open. The **Preview Grid** at the right shows what goes out: everything (Master), a zone group, or one laser per pane (pick it from the pane's header).

**Side panels.** Drag a side panel's edge to resize it, double-click the edge for the default size, or drag it far in to hide the panel. The small window icons at the right of the tabs, the **View** menu and these keys hide and show them: **Ctrl+B** (⌘B on a Mac) the left panel, **Ctrl+J** (⌘J) the bottom one, **Ctrl+Alt+B** (⌥⌘B) the right one. In the timeline editor Ctrl+B is the browser, **Ctrl+Alt+3** (⌥⌘3) the detail panel, as Ctrl+J consolidates there, and **Ctrl+Alt+V** (⌥⌘V) the preview. This computer remembers them, not the show.

### Grid

The performer's screen: 8 × 4 cells, one cue each. Click a cell to play or stop it, right-click or Alt-click (⌥ on a Mac) it to edit, and drag it to move it. A new project starts with 32 cues converted from BEYOND's stock workspace (statics, moving shapes, rings and lines, a row each), and **File > Open Example** opens a whole converted BEYOND page (`resources/examples/SOURCES.md`). Its **Split Across Zones** examples send each cue's repeated parts to zones of their own: Left and Right, or Zone 1 to Zone 8 once you add lasers to those groups. Column headers can give every cue in a column a default target.

**Browser** (the header's toggle or Ctrl+B, on the Effects tab too) lists cue files, effect files (✦), `.ild` files and shows from **This Project** (the saved show's folder), **Places** (folders you pin with **+**) and the examples: each example show's cues, and BEYOND's stock QuickFX effects, a folder per bank (`resources/examples/effects/SOURCES.md`). Drag a cue file or an `.ild` onto a cue cell, an effect file onto an effects cell, or a cell onto a folder to save it there as a plain EDN file (or use its menu's **Save to Project Folder**).

### Cue chain editor

**Edit Cue...** (or an Alt-click, ⌥ on a Mac) opens the cue's chain: presets from the Geometric, Wave and Beam tabs, each with its own parameters, target and item effects. Items can be grouped, reordered, copied and pasted. **⚡ Controls…** binds a key, MIDI note or OSC address to the cue, and **New Show from Cue** copies it onto a new timeline.

![The cue chain editor: a spiral with a comet trail and a rotation](docs/images/cue-chain-editor.png)

### Effects

Effect cells change every cue that plays. Click one on or off; a new project has a **Master** cell, wired to the intensity fader, and three rows of BEYOND's QuickFX effects, all off: colours, motion, and intensity, hue and colour chases. The Master runs last and dims what every effect cell does, its own cell's other effects included, so a Threshold cuts by the level before the dim. A click never switches a Master off; the Active box in its editor does. Right-click an empty cell for **New Reroute cell** or **New tap reaction**. A keyframe animation on a spatial driver (point index, X, Y, radial) can **Repeat** its keyframes across the frame and **Scroll** them, in cycles per beat or second; its **Edge** holds the end keyframes (Clamp) or blends the last back into the first (Wrap).

![The Effects tab: Hue drift, Wobble and Master on](docs/images/effects.png)

The effect chain editor (**Edit Effect Chain...**) has the effect bank in Shape, Color, Intensity and Zone tabs. Any number parameter can follow a modulator (here a sine wave rocks the rotation ±20° every two beats), or keyframes.

![The effect chain editor: a rotation driven by a sine modulator](docs/images/effect-chain-editor.png)

## What You Can Build a Cue From

- **Presets:** Circle, Square, Triangle, Spiral and Star (Geometric); Wave; Beam Fan and Horizontal Line (Beam); ILDA file (the ILDA tab's **Import ILDA or SVG…** plays an `.ild` file, or a logo's `.svg` drawn once into a one-frame `.ild`, looped, once or bounced, by frame rate or beats); Text (NewStroke, with accents, Greek and Cyrillic, or the Hershey Simplex, Script and Duplex faces); and two in the Abstract tab: Loops (one pen drawing a closed loop: circles, pretzels, petals, stars and spirals that twist with the beat) and Layered Waves (one line moved by up to three layers of waves, turned in 3D and copied in mirrors). Those two start from a strip of looks, show the figure moving beside the sliders, and hide the sliders that would do nothing.
- **ILDA export:** **Export .ild…** on a grid cell's menu, or on a show's row in the Shows tab, writes the cue or show to an `.ild` file.
- **Effects:**
  - Shape: Translate, Rotation, Scale (its Uniform Scale scales Y by X, its Smart Scale around the middle of what's drawn), Warp (a 4 × 4 grid of handles to drag: arches, bulges, pinches and pulled corners, each handle's X and Y animatable), Corner Pin, Decimate, Reveal (shows part of the drawn path: put End on a Sawtooth and the shape draws itself on).
  - Color: Set Color, Set Hue, Hue Shift, Oklab Hue Shift, Saturation, Color Filter.
  - Intensity: Intensity, Blackout, Threshold, Trace Fade (Comet).
  - Zone: Reroute.
  - Calibration (per projector): Axis Transform, RGB Curves, Corner Pin, Lens, Scanner Geometry, Grid Warp, Decimate.
- **Modulators** ([`src/laser_show/animation/modulators.clj`](src/laser_show/animation/modulators.clj)): Sine, Triangle, Sawtooth, Square, Random and Decay waves; Envelope, Step and Energy pulses; Position X, Position Y, Radial, Point Index and Angle, which vary a parameter along the shape; and MIDI CC, OSC and Fader, which follow a controller. Modulators count in beats or seconds, so they follow the tempo. A wave's **Spread** shifts it along the shape (Across: Points, X, Y, Radius or Angle), so a Sine on Translate Y runs along a line; spatial keyframes' **Moves** scrolls their profile along it.

In a geometric effect’s **Advanced** section, **Clamp after this transform** is on by default. Turn it off to let later transforms bring back coordinates outside `[-1, 1]`: X at `0.75` scaled by 2 and then by ½ ends at `0.5` with the first clamp on, or `0.75` with it off. The finished cue, and each projector’s calibration, still end bounded, before the safety zone.

## Projectors, Zones and Safety

### Projectors

**Scan** finds the IDN projectors on your network (and the devices of any installed output driver); **Add Manual...** adds one by its address. Each output is a card that comes in off, from Scan, Set up rig or Import alike, until you tick **On**. A laser whose safety zone was never drawn asks first, and keeps the whole range if you turn it on. Drag the cards (or use ◀ ▶) into the order the lasers stand in, left to right: the automatic groups (Left, Right, Center, Odd, Even) follow it, and **Middle laser** decides what happens to the one in the middle of an odd rig.

Select a card to configure it: its name, address and scan rate, the **Graphics** and **Scans the audience** boxes (each the same switch as its group's row under the cards: ticking one puts the laser in Graphics or Crowd Scanning), **Exclude from All**, the **Fit guard** (draw fewer points, then dim, when the frame won't fit the scan rate at the minimum fps), **Show test pattern** and **Identify** (with Stream on; never above half power, whatever the calibration), calibration effects, and its **Safety Zone**.

![The Projectors tab: three lasers, with a safety zone and one blocked area on Stage Left](docs/images/projectors.png)

The **Safety Zone** is the last stage before the wire, after calibration. Drag the green limit, and **+ Add blocked area** for red areas the light must never reach (up to 8). With Stream on, **Show test pattern** draws the limit and the blocked areas on the laser, so you can check them. **Copy to…** and **Mirror to…** reuse a zone on other projectors. The app clips every frame it sends to it, whatever driver it goes out through, and sends dark when a stage fails. It can't see where the beam really goes: it doesn't replace a hardware interlock, an emergency stop, scan-fail protection or a qualified operator.

### Zone Groups

Groups are where cues draw. **All**, **Left**, **Right**, **Center**, **Odd**, **Even** and one group per laser are automatic; **Crowd Scanning** (built in: it can be renamed but not deleted) and **Graphics** come with a new project, and **+** adds your own. A cue, an item or a column draws into one group or several (**Combine**). A cue's Target menu also has **Steps…**: the cue's target then steps through groups at a rate, on the beat or on a press (HIT, ACCENT, FLASH, a vibe change, a cue start or the Zone step key), drawn in a grid of groups by steps, where an empty step is a rest; **Start from** makes Alternate, Chase, Ping-pong, Random, Center-out or All on. A **Reroute** effect sends what is drawn into one group to another (Left to Odd, Right to Even, or everything to All); it sits on a cue, or in an effects-grid cell, where it moves every cue that plays.

![The Zone Groups tab: the Left group's lasers](docs/images/zone-groups.png)

A cue that can reach the audience (one that can draw on a laser in Crowd Scanning or set to **Scans the audience**) never plays from vibe mode unless the vibe allows it (see [Vibe Mode](#vibe-mode)).

## Output: IDN and Other Drivers

IDN output follows ILDA's IDN-Hello and IDN-Stream (UDP, port 7255 by default), with 16-bit X/Y and colour.

Every projector sends through an output driver. Two are built in: IDN, and **LSPS** (Laser Show Point Stream), a one-way UDP stream (default port 7266) for writing a bridge to other hardware in any language; add one with **Add Manual...** → Type: LSPS. More drivers load as add-on jars from the `addons` folder in the app folder (see [Where your files are](#where-your-files-are); **Settings → Add-ons → Install add-on…**, then restart). The app keeps the pacing, blanking and safety zones for every driver. See [`docs/OUTPUT_DRIVERS.md`](docs/OUTPUT_DRIVERS.md).

FB3, FB4 and ILDAWave play from a buffer the app keeps filled, 30 ms at first. **Settings → Buffer → Test this computer** plays your cues for 11 minutes, without sending anything to a laser, and says how short this computer can make it (15 to 60 ms). Shorter reacts sooner, but a laser goes dark for a moment if the computer stalls for longer than it did in the test. The number is this computer's and isn't saved in shows; a Lead typed on a laser's card wins over it.

An add-on can also bring **exporters**, which write a cue, a timeline show, the cue grid or an effects cell in another file format, from the **Export** menu on each. An exported file has no calibration or safety zone in it. See [`docs/EXPORTERS.md`](docs/EXPORTERS.md).

### Lasers before other programs

A laser can drop out or stutter for a moment when another program keeps the computer busy for longer than the laser's buffer lasts. So the app puts itself first each time it starts. There is nothing to set, and it can't be turned off.

| | What the app does | What the installer adds |
|---|---|---|
| Windows | The whole app goes above normal programs, at full speed with its window hidden too | Nothing: Windows lets an app do this |
| macOS | The show clock and each laser's thread are real-time, as audio apps' are; the rest of the app goes above ordinary programs | Nothing: macOS lets an app do this |
| Linux | Once the warm-up at the start is over, the show clock and each laser's thread are real-time, all of them or none | The `.deb` gives you permission for it, through a group, `lasershow`. **Restart once after installing** |

- **On Linux without the `.deb`** (the JAR, or from source) the app asks RealtimeKit, which most desktops have: enough for about 17 lasers. [`INSTALL.md`](INSTALL.md#linux) says what the `.deb` grants, to whom, its risk, and how to undo it.
- **Is it on?** Open the log (**Help → Open Log Folder**) and look for `priority:`. If the system refuses, a warning there says so, and the app runs as an ordinary program.
- **It can't do everything.** On a show computer, still close what you don't need. On a Mac, quit Messages, Phone, Contacts and Photos, or use an account without an Apple Account: their syncing caused the longest stalls we saw. Leave Low Power Mode off.

How it works and what it measured: [`docs/PROCESS_PRIORITY.md`](docs/PROCESS_PRIORITY.md).

### Supported hardware

| Hardware | How | Status |
|---|---|---|
| Any DAC that speaks IDN (IDN-Hello and IDN-Stream) | built in: **Scan**, or **Add Manual...** → IDN | Checked against idn-mock-receiver; not yet run on a real DAC |
| ILDAWaveX16 V1/V2 | built in (IDN), or the [ILDAWave add-on](https://github.com/zbear0808/laser-show-ildawave-addon) (its own UDP protocol) | The add-on is checked against a fake board, not yet run on one; it has no release yet, so build it from its repo |
| No laser: [idn-mock-receiver](https://github.com/zbear0808/idn-mock-receiver) | **Add Manual...** → IDN, `127.0.0.1` | Shows on screen what each laser would get |
| Anything with an SDK | an LSPS bridge you write ([`docs/OUTPUT_DRIVERS.md`](docs/OUTPUT_DRIVERS.md) §3) | One-way UDP, any language |
| Helios, Ether Dream, LaserCube, Pangolin FB3/FB4 | not yet | No driver for them exists yet |

No DAC is listed as working until someone has run it here. Third-party IDN adapters are untested.

## Input System

Cues, effect cells, the vibe keys, and a show (**Learn Control…** on its Shows row: a press starts or stops it) can be learned from a key, MIDI, OSC or a gamepad; a fader learns a MIDI fader or knob, a gamepad trigger or an OSC value.

- **MIDI** (**Settings → MIDI Configuration**): notes and CCs from every enabled device, with a channel filter. An input that is pulled out lets go of what it held, says so, and connects again when it is back. The inputs you connected are looked for all the time, by exact name: one that is out at the start, or that another program holds, connects by itself once it is there. **Disconnect** on a row forgets that input. MIDI timecode (24, 25, 29.97 and 30 fps) comes in the same way, for [timeline shows](#timeline-shows), from any input or the one picked in **Settings → Timecode**.
- **MIDI Clock** (**Settings → MIDI Clock**, all off by default). None of it lights the lasers during E-STOP.
  - **Follow MIDI Clock** takes the BPM from a DAW's or drum machine's clock (the mean of its last 24 ticks, to 0.1 BPM) and once a second puts a drifted beat back on it. The BPM field and TAP then do nothing, and it and Link sync turn each other off. Timeline shows take the tempo but aren't moved.
  - After a Start, or a Continue from a Stop or Song Position the app heard, the beat is the song's. Joining mid-song, or a clock from another input, gives no downbeat, so the app keeps the beat it has: tap the beat before you turn Follow on, or press Retrigger on a beat. Stop, BLACKOUT and E-STOP don't lose it.
  - **MIDI Clock transport**: Start and Continue play (Start also lines up the beat), Stop stops. **MIDI Machine Control**: MMC Play and Deferred Play play, Stop and Pause stop, for commands sent to all devices (127) or to the **MMC device ID** set there. MMC Locate is ignored, and a Song Position Pointer only says where the next Continue starts.
  - **Clock and MMC input** takes them from one MIDI input only (Any input by default). With two clocks at once there's no tempo, so pick one.
- **OSC** (**Settings → OSC Configuration**): a server (port 9000 by default) with address mappings; **Load Defaults** gives TouchOSC-style ones. If another program has the port, it stays on and listens once the port is free, or on another port you type.
  - A message without arguments (QLab's default, and Companion's action without arguments) is a tap: a press and its release. A press with an argument, such as Companion's `/x 1`, holds a vibe key or a While-held cue until a release comes. After 60 s the watchdog lets go of the key or cue, and of a hold on E-STOP, which then clears nothing.
  - The integers 0 and 1 are off and on, until the address has sent a value above 1: from then on its integer 1 is one step of 127.
  - An address that has sent any value above 0 other than 1 is a fader: **Learn Control…** skips it, and without a mapping it presses only when it rises from 0.
- **Gamepad** (**Settings → Gamepad**): Xbox-style controllers (through Jamepad). Learn a button like any other control; **Enable gamepad input** turns them off.
- **Ableton Link** (**Settings → Ableton Link**, or the toolbar button): follows a Link session's tempo and beats, through Carabiner. Link itself starts off each time: turn it on there or with the button.
- **Pro DJ Link**: see [Rekordbox and CDJs](#rekordbox-and-cdjs).

These settings are saved on this computer, not in the show, as are the timecode source and the window's size. (The controls you learn are saved with the show.) A change in **Settings** saves itself and doesn't make the show unsaved. At the next start the inputs reconnect, the OSC server and the LTC input open and the CDJ network joins as you left them; opening a show or **File → New** never changes them.

To play a cue from your keyboard, right-click its cell, choose **Configure Controls…**, click **Learn Control…**, and press a key such as **1**. Choose **While held (momentary)** before learning if the cue should stop on release. Bindings are saved with the show. A MIDI binding names its controller as your computer reports it ("APC40 mkII · Ch 1 Note 36"), so two controllers on one channel play their own bindings; on a computer where the controller has another name, learn it again. **Settings → Keyboard** turns keyboard controls on or off.

Keys work in the main window and non-modal editors. Text fields keep what you type, and a focused editor keeps the keys it edits with (Space still toggles a step in the step grid); elsewhere a bound Space overrides Play/Stop. In the timeline editor Space plays from anywhere but a text box, a focused button included, and Enter, Escape or a click elsewhere leaves the box. Escape cannot be bound: it is BLACKOUT in every window. Where it has something to cancel it only does that, and the next press is BLACKOUT: a learn, a rename, a drag, a selection or a picked point, an open list or colour palette, the text in the Shows search, an item playing from a focused row of the timeline's browser or the file browser, or a window with a Cancel button. Holding it down counts as one press. Ctrl/Cmd/Alt shortcuts keep their usual behavior. Keys follow your keyboard layout, Shift does not create a separate binding, and leaving the window releases held keys.

## Timeline Shows

The **Shows** tab is the project's library of timelines. Choose **+ New Show** for a blank timeline, or **New Show from Cue** in the cue chain editor to copy a grid cue. The original cue stays in the grid.

A new project comes with one show, **First Light**: 64 bars, about two minutes at 120 BPM, at whatever BPM the app is at. Double-click it to play it, or right-click it and choose **Open in Editor** to see how it's made: a track for each place it draws, clips with effects, automation and an Intensity fade. Its big pictures are on **Graphics**, and its **Reroute** sends Graphics to Center so they show on any rig: with a laser of your own in Graphics, turn the Reroute off. A show with a Reroute can't be recorded into; remove it first.

- **Find and edit:** type in the search field or click a column header to sort. To change metadata, select the cell, click it again, type, and press Enter. To edit tracks and clips, right-click the row and choose **Open in Editor**.
- **Play by hand:** double-click a row, or select it and press Enter. Use the bar below the table to pause, seek, stop or move to the next show; **⏮** goes back to the start of this one, and **Loop** loops it, the same loop as in the timeline editor. Space in the table pauses or resumes the show. One show plays by hand at a time: playing another, here, in the timeline editor or with Record, stops it, unless a While-held key holds it.
- **Follow timecode:** give the show a locked BPM, a duration and a **TC start** (where beat zero falls), then set **Sync** to **TC**; Off plays it by hand again. Overlapping shows can't both be enabled from the table. **Settings → Timecode** picks where timecode comes from: MIDI timecode (MTC), or SMPTE LTC on an audio input (pick the input and its channel; the signal meter says whether LTC arrives, and an input that is unplugged opens again once it is back; one that keeps stopping within half a minute waits for **Refresh**, so a bad cable can't restart a show over and over). It also sets an **offset** (−500 to 500 ms; positive runs the show earlier) and a **freewheel** (how long a lost signal carries on before the show goes dark, 500 to 5000 ms). Art-Net timecode joins the list once the app listens for Art-Net.

In the timeline editor, **Bars | Time** switches the ruler. Space plays from the cursor, wherever the keyboard is but in a text box; Enter, Escape or a click elsewhere leaves the box. Playback stops at the end unless **Loop** is on. The first time, Loop covers the time you've selected, or else the whole show; after that it keeps its range. With nothing selected, **Loop bars** at the lower left shows that range and takes one: `9-12` is the start of bar 9 to the end of bar 12, `9.3-12.2` goes by beats too. It is also in the toolbar's **»** menu when Loop is. Loop's tooltip names the bars, and says when switching it on would take a playing show back to them.

![The Shows tab: six shows, two following timecode, one playing](docs/images/shows-library.png)

The timeline editor holds tracks in folders, with clips you can drag, trim and give their own effects. Each track and clip can have its own target, and the inspector below sets the show's length, locked tempo, timecode start and sync. Select a clip and its preset's own settings (colour, size, a text clip's words) are folded under its name, start, length and target: click **Circle settings** to open them, for every clip until you fold them again. A grid cue's clip lists the presets in it: click one to change its settings, in this clip only. A track lists its clips and a folder its tracks: click one to go to it, and Escape to come back to the list. While the show plays, the preview at the lower right draws it alone, without the cues that play beside it, in the same panes as the main window's Preview Grid. While it's stopped, the preview shows the moment at the cursor, or the middle of the selected clip when the cursor is outside it. "Not sent" under it means what it says: no laser gets that picture.

**Select and trim clips:** click a clip anywhere to select it, Ctrl/Cmd-click to add it to the selection or take it out, Shift-click to add it. Drag an edge of a selected clip and every selected clip's edge moves by the same amount, each as far as it can. The panel below sets the length, target and colour of all of them at once, and their preset's settings when they are one preset; it says **Mixed** where they differ. Drag one of them onto another track and they all move as many tracks, in time and down or up, keeping their places; they stop where the first of them would leave the show. With a stretch of time selected, a Shift-click below a clip's title makes that longer instead.

**Fold effect cards:** double-click a card's header, or click its arrow, to fold it to a narrow strip that keeps its on/off switch, its name and marks for what moves it: **●** curves, **○** a curve overridden by hand, **◆** keyframes, **∿** a modulator. Double-click the strip or click its arrow to open it again; a click on the effect's name in the timeline opens it too. **Fold all**, right of the EFFECTS title, does every card.

**One effect on several clips:** select them and double-click an effect in the browser, or drag it onto one of them: each gets its own copy, in one step. The clips that will get it are outlined as you drag. While they stay selected, the effects they all have show as cards, and a change on one reaches every clip. An effect set differently on one of them, or with curves or keyframes, can only be turned on or off or removed there, and its card says what differs.

**Replace what a clip draws:** right-click the clip and choose **Replace with** the look picked in the browser, or one from its list. It keeps its place, length, colour, target and effects, and nothing beside it is cut. With several clips selected, or a stretch of time, all of them change in one step. A look dragged from the browser onto a clip replaces it the same way, and the clips that will change are outlined; on an empty part of a track it adds a clip. To lay a look over part of a clip, put the cursor there and double-click the look.

**Select time:** drag across a track, or several, then right-click it or the ruler. The menu says which bars you've selected and has **Insert Silence** (Ctrl/Cmd+I), **Duplicate Time** (Ctrl/Cmd+Shift+D), **Delete Time** (Ctrl/Cmd+Shift+Delete), **Cut**, **Copy** and **Paste Time** (Ctrl/Cmd+Shift+X, C and V), **Loop Selection** (Ctrl/Cmd+L) and **Select Loop** (Ctrl/Cmd+Shift+L). They act on every track. A clip's right-click menu has them under **Time**.

**Keys in the timeline editor** (Ctrl is ⌘ on a Mac, Alt is ⌥):

| Key | |
|---|---|
| Space, Shift+Space | play from the cursor, pause or carry on |
| Home | the cursor to the start |
| Ctrl+Shift+Space | the cursor to the playhead |
| Escape | cancel a drag, or clear the selection; with nothing selected, BLACKOUT |
| ← →, Shift+← → | move what's selected one grid step, make the time selected longer or shorter |
| Ctrl+A | select every clip |
| Ctrl+X, C, V, D | cut, copy, paste, duplicate |
| Delete | delete what's selected |
| Ctrl+E, Ctrl+J | split at the cursor or the time selected, consolidate |
| Ctrl+U, Ctrl+Shift+U | quantize, its settings |
| 0 | deactivate or activate the clips, or the track |
| Ctrl+I | insert silence |
| Ctrl+Shift+X, C, V, D | cut, copy, paste, duplicate time |
| Ctrl+Shift+Delete | delete time |
| Ctrl+L, Ctrl+Shift+L | loop the selection, select the loop |
| Ctrl+T, Ctrl+R | add a track, rename the one selected |
| Ctrl+G, Ctrl+Shift+G | group the track in a folder, ungroup the folder |
| S, C, U | solo the track, arm it, fold the folder |
| Alt+Plus, Alt+Minus | a taller or lower track |
| Enter, Ctrl+↓, Ctrl+↑ | comp the range selected on a take, the next take, the one before |
| A, B | Automation Mode, draw automation |
| Ctrl+1, Ctrl+2 | a finer or coarser grid |
| Ctrl+3, Ctrl+4, Ctrl+5 | triplets, snap, grid lines that follow the zoom |
| Plus, Minus | zoom in, out |
| Z, X | zoom to what's selected, and back |
| W, H | fit the whole show, scroll to the top track |
| Alt+Shift+F | follow the playhead |
| Ctrl+F | search the browser |

**Import MIDI notes:** the folder button in the timeline toolbar has **Import MIDI Notes…**, which reads a `.mid` file into a new folder, a track for each MIDI track that has notes. Notes land by beat from the start of the show; the file's tempo is ignored. A note is a placeholder: it makes no light, but moves, trims, snaps and quantizes like a clip. To make it a cue, drag a preset or grid cue from the browser onto it (every selected note converts when you drop on one of them), or select notes and use **Convert** in the inspector or the right-click menu.

![The timeline editor: a show playing, a clip's settings and effects below it and the show's preview at their right](docs/images/timeline-editor.png)

### Recording a performance

Play the vibe pads or your controller while a show plays, and record what you play into its tracks, much as Ableton records MIDI:

- **Record:** under a track header's **Records**, choose what the track records (HIT, ACCENT, FLASH, VIBE, BLACKOUT, the Look, Fader 1, Fader 2) and arm it, or choose **Record ▸ Add performance tracks**. Press **●** (or F9, or a control you learn in **Record ▸**), with a count-in if you like. Clips grow under the playhead as you play. With the loop on, each pass becomes a take. **Overdub** adds to what's there, and **Punch** records only inside the loop brace.
- **Takes and comping:** show a track's take lanes, drag a range on a take and press Enter to comp it into the main lane, or try the next and previous take with Ctrl/Cmd+↓ and Ctrl/Cmd+↑. Ctrl/Cmd+E splits a clip at the cursor. Nothing on the main lane is lost: what no take holds goes into a "Kept" take.
- **Quantize:** Ctrl/Cmd+U quantizes the selection and Ctrl/Cmd+Shift+U opens its settings (grid, triplets, start and end, amount). **Record Quantization**, in the toolbar's Quantize menu, quantizes each pass as it's written.
- **Capture:** keeps what you just played on the armed tracks as a take, even if you never pressed Record. It keeps the pads, not the look or the faders.
- **Replay:** a recorded show plays back its presses, its look, its BLACKOUTs and its fader moves. Its look wins until a VIBE or FLASH press, a vibe pad or a vibe select hands it back to you; **Back to show** on the Perform tab returns it. Fader 1's curve only dims the show, on top of the live Master, and no live effect cell undoes it.

What a recorded show saves is in [`docs/RECORDED_SHOWS.md`](docs/RECORDED_SHOWS.md).

## Rekordbox and CDJs

Shows can be matched to the songs in a DJ's rekordbox library and kept in sync with Pioneer CDJs.

- **File → Import from rekordbox…** reads a CDJ USB stick (choose its top folder, the one holding `PIONEER`) or a rekordbox XML export (rekordbox: File → Export Collection in xml format). Pick a playlist: each track is matched to a show (by track fingerprint, ISRC, library ID, or title, artist and length), or gets a new show with its title, artist, BPM, key and length. Beat 0 lands on the track's first downbeat. Then choose how the shows sync:
  - **Timecode, one hour per track** (track 1 at 01:00:00:00) or **back to back**, for setups where another program sends timecode (ShowKontrol, Beat Link Trigger, TimecodeLink). **Copy offset list** gives the start of each track.
  - **Follow the CDJs**: no timecode at all.
- **Settings → CDJ network (Pro DJ Link)** joins the players' network. Use a wired connection on the players' switch, and don't run rekordbox on the same computer (both need the same network port). The deck table shows each deck's track, the BPM it is playing at (with pitch), whether its position is exact (CDJ-3000) or estimated from beats (older players), and the show it matched. Players that only read OneLibrary (CDJ-3000X, XDJ-AZ, Opus Quad) don't report their tracks yet: use timecode with those.
- A show set to **Sync: CDJ** (Shows tab, or the timeline inspector) plays whenever the driving deck plays its track, at that track's position, through pitch changes (and, on CDJ-3000s, exactly through loops and cue jumps; older players catch up at the next beat). The driving deck is the tempo master, else the most recently started on-air deck. Paused means dark. Nudge a show's alignment by ±10 ms or ±1 beat from the now-playing bar while it plays.
- No CDJs at hand? Simulated decks run from the REPL: see `laser-show.input.djlink-sim` and the helper in `dev/user.clj`.

This uses [beat-link](https://github.com/Deep-Symmetry/beat-link) and [crate-digger](https://github.com/Deep-Symmetry/crate-digger) by Deep Symmetry. The Pro DJ Link protocol is reverse-engineered, not certified by AlphaTheta, and a player firmware update may break it.

## Vibe Mode

Busk a show with five keys and two faders. Cues are grouped into **vibes**, each a feel ("Calm", "Groove", "Peak"): a pool of cues for each key, an optional bed underneath, and an FX set of effect cells that switch on with the vibe. A key means the same in every vibe, only what is behind it changes, and a pool never plays the same cue twice in a row. Set up on the **Vibes** tab, play on the **Perform** tab (with the mouse, a touchscreen, or learned keyboard, MIDI, OSC or gamepad controls).

| Key | Press | Release |
|---|---|---|
| **HIT** | the next cue of the vibe's HIT pool; taps the tempo | a quick tap (under 150 ms) decays after the vibe's beats (1 by default); held longer, it stops |
| **ACCENT** | the same from a second pool, layered over HIT | the same (2 beats by default) |
| **FLASH** | the vibe's flash cue and flash effects; a solo flash steps the others aside | the look returns |
| **VIBE** | – | a tap goes to the next vibe; a hold of 0.6 s locks the vibe |
| **BLACKOUT** | everything dark at once, test patterns too; HIT, ACCENT and FLASH stop, the rest is held. Every press does it again | nothing: the next start (a cue, a vibe key, VIBE, a show, Space) brings back what was held with it |

| Fader | |
|---|---|
| **1 Intensity** | master brightness (the Master effect cell a new project has); full until moved |
| **2 Morph** | whatever the vibe wires to it (**Add Morph to** in the Morph meter's right-click menu on the Perform tab: size, spin or colour); nothing until wired |

**Setup:** make cues on the Grid tab → on the Vibes tab add vibes (**New vibe**, or **One vibe per group** under its arrow) and click cells into its **HIT**, **ACCENT**, **FLASH** and **BACKGROUND** tabs → on the Perform tab, **Learn all** and press your five keys in order, and right-click each fader's meter, **Learn Fader…**, and move it → play. The tab's checklist says what is left, its lint what to fix (the tab's label counts the errors).

**One vibe per group** needs no clicking: each cue has a group (Blank, Shapes, Rings, Lines or Graphics) worked out from what it draws, and a group's vibe picks its cues, and the effects that suit them, from the grids at every press. A new cue is on Perform at once. Right-click a cue, **Group**, to file it elsewhere; **Make Editable** on the Vibes tab keeps today's picks to change by hand. The default show's vibes are these.

![The Vibes tab: the Shapes vibe's HIT pool, four cues from row A](docs/images/vibes.png)

![The Perform tab: HIT held on a cue with steps, and the STEP pad below](docs/images/perform.png)

**Tap reactions:** a press can also move effects. Each of those tabs' **Tap reactions** menu (the VIBE key's is on BACKGROUND) adds an effect cell to the vibe that follows its presses: Punch, Pump, Step colour or Step spin on HIT, Flip or Scatter on ACCENT, Swell or Strobe while FLASH is held, Fade in on a vibe change, and Energy, which grows the look as you tap faster. They are ordinary modulators you can edit. To move a cue between places on a press, give it **Steps…** that step on that press; Perform's **STEP** pad, shown while a cue has steps, presses the Zone step key.

**Auto-advance:** with **AUTO** on (Perform tab, off by default), a vibe that has played 45 s changes to the next at a phrase gap (no key down, two beats without a HIT), or when FLASH is let go. A locked vibe stays.

**Safety:**
- A cue that can reach the audience (one that can draw on a laser in Crowd Scanning or set to Scans the audience) is never picked unless the vibe ticks **Allow audience cues**. Perform then says AUDIENCE ALLOWED, and AUDIENCE on each pad that may play one. Unticking it stops such a cue at once. A cue whose steps light such a group on any step counts as one on every step. Nor does a vibe switch on an effect cell whose Reroute can send pictures there (Perform says which).
- **BLACKOUT** (Perform's pad, its learned key, the button in the toolbar and the timeline editor's top bar, **Transport → BLACKOUT** and Esc) goes dark at once and holds what was playing; every press does it again, and nothing brings the light back by itself: not auto-advance, nor a vibe edit. The exception is a show that timecode or a CDJ starts: it lights once nothing is held. The next thing you start (a cue, a vibe key, VIBE, Space or a show) brings the held cues and the bed back with it.
- **E-STOP** (the red button in the toolbar and the timeline editor's top bar, and **Transport → E-STOP**) is the emergency stop. It goes dark at once and stops every cue. While it is on nothing lights: a cue you start waits, Play is refused, and a show that timecode or a CDJ takes over waits too. It clears only when its button is held for 1 s and let go, and then nothing comes back: the stage stays dark, as after BLACKOUT, until you start something. The menu only turns it on, and New and Open leave it on. It's a software control: keep the projector's own emergency stop in reach.
- **SHOW LOCK** (Perform header) refuses what would change the show under you until you unlock it: moving, clearing or pasting cells, undo and redo, New, Open and Save, vibe edits, projector and zone group changes, a timeline show's tempo and timecode start, removing a cell's controls or changing their behavior, and showing the test pattern. The pads, BLACKOUT, E-STOP, Stop, Play, grid clicks, the global tempo, streaming, learning an unused control and hiding the test pattern always work, and Exit still asks about unsaved changes. A learn that would take a control from another cue, effect, show, pad or fader is refused, and the notice says whose it is.
- A key that holds HIT, ACCENT, FLASH or VIBE for 60 s is let go of as stuck, and its pad says so; the key's next press plays again. A While-held cue switches off after 60 s too, whatever holds it, and the status bar says so; its later release does nothing. A While-held effect cell has no limit, since ending one that dims, such as the Master, would make more light. A hold on E-STOP is let go of as well, and clears nothing. MIDI All Notes Off (CC 123), All Sound Off (CC 120) and disconnecting a MIDI device let go of every key.
- Playing while nothing streams shows **NO OUTPUT** on Perform.

**Pads:** blue is held, red is BLACKOUT on, an orange border is learning, dim is no vibes or E-STOP, and AUDIENCE means it may reach the crowd. The bar under a pad flashes on each press.

## Saving Your Work

- **Projects** (**File → Save**, **Save As...**, **Open...**) are `.zip` files, saved in `Documents/LaserShow` by default (your home folder's `LaserShow` when there's no Documents folder). One holds the cue and effect grids, the Shows library, vibes and zone groups, with a copy of the rig. New, Open and Exit ask before they drop unsaved changes.
- **The rig** (your projectors, their order, calibration and safety zones) lives on its own in the app folder (rig.edn) and saves itself after every change, so it stays the same whatever project you open. When a project's rig doesn't fit your lasers, Open shows a report of what doesn't, with a fix for each; with no laser on yet, it offers to set your rig up from the project's.
- **Undo** (**Edit → Undo**, Ctrl/Cmd+Z) keeps the last 50 edits, each named in the menu. An Undo or Redo that would let light out (turn a laser on while streaming, take an audience laser out of Crowd Scanning or put it back in All, or give a zone a larger area) asks first; one that turns a laser on or off says so.
- **File → Import from rekordbox…**: see [Rekordbox and CDJs](#rekordbox-and-cdjs).

### Where your files are

Shows go where you save them. Everything else (the rig, this computer's settings, the recent shows, the add-ons) is in the app folder; a show carries only a copy of the rig. [`INSTALL.md`](INSTALL.md#where-your-files-are) has each system's folders.

## Reporting a Problem

- **Help → About** shows the version you're running.
- **Help → Open Log Folder** opens the folder that holds `laser-show.log` (and up to four older `laser-show.1.log` … `laser-show.4.log`, 5 MB each). Each run adds to it, starting with a line that names the version, your OS and Java.
- When something goes wrong, note the time, then attach `laser-show.log` to your report, with the version and what you did just before. If the app couldn't start at all, its message names the same folder.

## Current Work
general performance improvements for frame generation



## Non-Goals

This project intentionally does not include the following features:

### High-Quality / Realistic Visualization

Real-time, photorealistic laser visualization is computationally expensive and would be better suited as a standalone application. The current preview is already the highest cpu user in the app, so i don't want to make it worse. 

**If you need visualization**: Check out the [IDN Tools project](https://gitlab.com/laser_light_lab_uni_bonn/idn-npp/idn-tools) which includes visualization tools for the IDN protocol.

### FFT / Live Audio Analysis

Live audio analysis (FFT) is typically noisy and unreliable for direct show control. The signal requires heavy smoothing and filtering to be usable, which is better handled by specialized tools. 

**Instead**: Use external applications (Python scripts, TouchDesigner, Max/MSP, etc.) to analyze audio and send pre-processed OSC or MIDI cc to this application. This separation of concerns allows you to use the best tool for audio analysis while keeping this application focused on laser control.
also, if you're looking for live audio bpm syncing use [WLEDAudioSyncRTBeat](https://github.com/zak-45/WLEDAudioSyncRTBeat)  

### Live Audio Playback

 This is because features that i want to implement down the road like timecode syncing and tempo adjustment become MUCH harder when you also have to deal with an audio stream, and that's not even considering various formats' audio decoding. 

**Instead**: Play audio in an external tool such as TouchDesigner or Max for Live, and send MIDI timecode to a [timeline show](#timeline-shows).

## Future Possibilities

Possible additions to the timeline editor:

- **Pre-compilation**: Option to pre-render all IDN frames for maximum stability during playback

## License

Laser Show is free software under the [GNU General Public License version 3](LICENSE), with two additional permissions ([`LICENSE-EXCEPTIONS.md`](LICENSE-EXCEPTIONS.md)):

- **Libraries:** it may be combined with Clojure, beat-link and the other libraries it uses, many of which are under the Eclipse Public License, a licence the GPL alone doesn't allow combining with.
- **Add-ons:** an add-on that talks to Laser Show only through its add-on interface (`laser-show-addon.edn`, `laser-show.output.api`, the driver contract in [`docs/OUTPUT_DRIVERS.md`](docs/OUTPUT_DRIVERS.md) and the exporter contract in [`docs/EXPORTERS.md`](docs/EXPORTERS.md)) may use any licence, open or closed.

The libraries and files it includes, and their licences, are listed in [`THIRD-PARTY-NOTICES.md`](THIRD-PARTY-NOTICES.md).

## Contributing

This is an independent project. Feel free to fork and modify for your needs. [`QUICKSTART.md`](QUICKSTART.md) says how to run, test and build it from source, and [`CONTRIBUTING.md`](CONTRIBUTING.md) covers contributions.
