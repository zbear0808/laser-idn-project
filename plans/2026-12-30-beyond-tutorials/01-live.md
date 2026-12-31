# Playing live: jobs in BEYOND's tutorials, and here

**Status:** Review (2026-12-30)   **Last verified against:** 3a7208f7a

## The short version

BEYOND keeps a panel of live sliders (size, position, brightness, colour, speed) beside its grid, and each one changes everything that plays with one drag. This app has no slider like that on screen: Perform's Intensity meter looks like one and can't be dragged. Staggering a move across the lasers is two inputs there and about 26 here for four lasers. Cues have keys from the start there, and a stock pad controller is one file to load; here each cue learns its own control. The Grid can't swap looks across columns, go back a look or fade between looks, and nothing plays one show after another. This app is easier for sending every cue somewhere else by default, and for giving a control a job, since it learns the control instead of asking for an address or a script.

What surprised me: a cue editor tooltip says the toolbar's Trigger can set While held for every cue, and it can't. The code can tap the tempo from a learned control, but no menu offers that.

30 jobs: 12 can't here, 8 much easier there, 7 about the same, 3 easier here.

**How I counted.** "Here" is read from the code and never run. Hovering over a submenu is free. A typed value with its Enter is one input. File paths are under `src/laser_show/`. "Can't here" means no way that does the job as asked; a workaround is named where there is one.

## Jobs

### A1. Same move on every laser, each a little later
- **Job:** the rig does one move as a ripple instead of in step, dialled in while it plays
- **BEYOND, 2 inputs** (counted from pictures): open the Master tab, set the cue time shift in beats. Saving it in the cue is 5 more (right-click, properties, Shift tab, value, Close). `8bq1NaAyW8M 0:04-0:28`, 2026. The Q-Shift way is also 2: its tab, then drag a pad up and sideways, `qc6p4ZWjOPU 0:43-1:43`, 2024. The cue must already go to several zones
- **Here, about 26 inputs for 4 lasers, 7 more for each extra one** (read, not run): Alt-click the cue; copy its item and paste it 3 times (4); for each copy click it, its Target chip and a laser (12); for 3 copies click the moving effect, its Phase field, and type (9). `views/dialogs/cue_chain_editor.clj:245`, `animation/modulators.clj:50`. It works only when a modulator with a Phase makes the move; a keyframed cue has none
- **Verdict:** much easier there. No setting here offsets a cue by laser
- **How often:** every show with several lasers
- **A walk could try it:** yes, with four lasers in the rig; it can be judged in the preview
- **Already tracked:** `plans/2026-12-15-space-time-modulation/00-plan.md` S5, Laser delay: open, not blocked

### A2. The light jumps from laser to laser on the beat
- **Job:** one laser lit at a time, round the rig
- **BEYOND, 2 inputs with a dimmer pad already made, about 7 without** (from narration): Q-Shift tab, drag the pad; making one adds select the pad, A, brightness, B, brightness. `lnOx11g4rrs 0:11-0:28`, 2026; `egQzTecC2y4 0:32`, 2024. Which pads are stock isn't clear: three recordings show three sets
- **Here, 10 inputs for 4 lasers** (read, not run): Alt-click the cue; Target chip, tick the 4 lasers under Combine, click away (6); chip, **Steps…**, **Chase** (3). `routing/step_grid.clj:186`, README § Zone Groups. Left and Right alternating is only 3: Alt-click, chip, **Steps…**
- **Verdict:** about the same once BEYOND's pad has to be made. Its pad then works on every cue; steps here belong to one cue
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no

### A3. Shrink, move or dim everything that plays
- **Job:** pull the whole look in for a quiet part, and open it on the drop
- **BEYOND, 1 input** (counted from pictures): drag the slider in Live Control, which stands open beside the grid. `yl3eorIEP0E 0:36` (a stock install), 2026; `qc6p4ZWjOPU 0:58`, 2024
- **Here, 5 inputs for size** (read, not run): Effects tab, double-click an empty cell, **Scale**, drag a handle, tick **Active**. Later drags are 1 each while that window stays open. **Brightness is 3:** Effects tab, Alt-click Master, drag **Until moved**; that stops working once a real fader has moved. `views/dialogs/effect_chain_editor.clj:57`, `animation/modulators.clj:102`
- **Verdict:** much easier there. Perform's Intensity meter invites a drag and takes none: it is a progress bar with a right-click menu (`views/components/slider_meters.clj:93`)
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** the meter only, `plans/2026-12-03-ux-review/09-task-analysis-ia.md` §5 item 4; size and position, no

### A4. Bring an effect in gradually
- **Job:** a colour or a pulse creeps in over a build, instead of switching on
- **BEYOND, 4 inputs** (counted from pictures): QuickFX tab, row slider down, click the effect, slider up. `Jd6a4Rdlwwg 0:40-1:20`, 2016; `XYd7GnbQYtw 2:09`, 2020
- **Here:** an effect cell is on or off (`events/handlers/effects.clj:24`). A Fader modulator can drive one number inside an effect, so a wobble can grow, but Set Color has no amount to raise
- **Verdict:** can't here for an effect as a whole
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no

### A5. A cue that shows only while I hold the mouse
- **Job:** stab any cue on the beat and have it gone on release
- **BEYOND, 1 input, then every cue does it** (counted from pictures): **Flash** in the toolbar. `4s08c5LwmFk 0:47-1:09`, 2020
- **Here, 4 inputs for each cue** (read, not run): Alt-click it, Trigger list, **While held**, Close. `views/dialogs/common.clj:61`
- **Verdict:** much easier there: 32 to 1 for a row of eight. The toolbar's Trigger offers only Default, Toggle and Retrigger (`views/toolbar.clj:31`), though the cue editor's tooltip says it can set a mode "for every cue" (`views/dialogs/common.clj:89`). Set to Toggle or Retrigger it also overrides a cue's own While held (`state/extractors.clj:65`)
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no

### A6. Swap looks with one click
- **Job:** press the next cue and the last one goes, wherever both are
- **BEYOND, 1 input a change** (counted from pictures): One Cue is a toolbar button. `4s08c5LwmFk 1:09-1:33`, 2020
- **Here, 2 inputs a change** (read, not run): click the old cue off and the new one on, with a dark gap or a doubled picture between. A column can play **One at a time**, 2 inputs from its number, but only within that column. `views/components/target_control.clj:191`, `timeline/playback.clj:106`
- **Verdict:** can't here across columns
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** columns were built and chosen by the owner (`2026-12-15-one-at-a-time`, Q1); the whole grid, no

### A7. Go back to the look before
- **Job:** the new cue is wrong; return to what was up
- **BEYOND, 1 input** (from narration): **Back**, or **Swap** to go between the last two. `4s08c5LwmFk 1:36-1:56`, 2020
- **Here:** remember which cells were lit and click them. Undo is for edits
- **Verdict:** can't here
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### A8. Fade from one cue to the next
- **Job:** a soft change in a slow song
- **BEYOND, 1 input** (from narration): **Transition** in the toolbar; 2 more pick its kind. `4s08c5LwmFk 0:47-1:09`, 2020
- **Here:** a cue starts and stops as a cut. Vibes have a **Fade in** reaction on a vibe change, which dips the new look and doesn't blend two
- **Verdict:** can't here
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** decided: the owner chose a cut (`2026-12-15-one-at-a-time`, Q4)

### A9. Play the cues from the computer keyboard
- **Job:** busk with no controller
- **BEYOND, 0 inputs to set up** (counted from pictures): each cell shows the letter that plays it. `4s08c5LwmFk 3:35`, 2020; letters visible at `yl3eorIEP0E 0:36`, 2026
- **Here, 3 inputs for each cue, 24 for a row** (read, not run): right-click, **Learn Control…**, press the key. `views/components/trigger_bank.clj:74`, README § Input System
- **Verdict:** much easier there. A new project has no keys (`state/domains.clj:256`), and a learned cell shows ⚡, not which key. R, Space and Delete already have jobs, and a learned key overrides them
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### A10. Plug in a pad controller and play
- **Job:** an APC40's pads fire the cues, its faders work, its lights show what plays
- **BEYOND, 12 inputs** (counted from pictures): Settings, MIDI device settings; pick the input and output (4); Configure, Open, the supplied map, Open; OK twice. `8j0LSUu9lxA 0:43-1:35`, 2020; `6ZGnCcp4BoQ 1:17-1:56`, 2012
- **Here, about 98 inputs for the 32 stock cues** (read, not run): Settings tab, **Connect**, then 3 for each cue. Faders come after that, and the pads stay unlit: the app sends no MIDI
- **Verdict:** much easier there. No ready-made maps, no way to learn a block of pads, no lights
- **How often:** once for each show file and controller, then every show relies on it
- **A walk could try it:** no, it needs MIDI
- **Already tracked:** lights, `plans/2026-12-09-protocols/01-phase-p1-midi-osc-ilda.md` S4-S5; ready-made maps are option B of its Q-PR-1-a, not chosen

### A11. Give a spare controller button a job
- **Job:** this button should do that
- **BEYOND, about 12 inputs** (from narration): device settings, Configure, the MIDI-to-script page, press the button, open its script, search the commands, pick one, OK out. `CoFCl92Lcdo 0:50-2:17`, 2016
- **Here, 3 inputs** (read, not run): right-click the cue, effect, show or pad, **Learn**, press the button. `views/components/trigger_bank.clj:74`
- **Verdict:** easier here for anything that can be learned. BEYOND reaches any command; here TAP, Retrigger and Next show have no Learn. The handler knows a tap-tempo action (`events/handlers/triggers.clj:85`) that no menu makes, though the learned HIT key taps the tempo
- **How often:** often
- **A walk could try it:** yes, with a key as the button
- **Already tracked:** no

### A12. The same pads play the next page of cues
- **Job:** forty pads, two hundred cues
- **BEYOND, 1 input** (from narration): the controller's page button, once mapped. `zDBuWXk2kFw 1:03`, 2013; `dtYafLfp2WA 7:00`, 2025
- **Here:** each pad belongs to one cue, and the grid is one long page. Vibe mode does this for its five keys only: VIBE changes what is behind them
- **Verdict:** can't here on the grid
- **How often:** every show with a pad controller
- **A walk could try it:** no, it needs MIDI
- **Already tracked:** no

### A13. Let it play by itself for a while
- **Job:** the operator steps away and the looks keep changing with the beat
- **BEYOND, 1 input** (from narration): Virtual LJ in the toolbar; its right-click menu sets how many beats each cue plays and whether the order is random. `4s08c5LwmFk 3:02`, 2020
- **Here, about 11 inputs for four cues in a fixed order** (read, not run): Shows tab, New Show, its name, right-click, **Open in Editor**, drag in four grid cues, Loop, play. Perform's **AUTO** changes the vibe, but a vibe's HIT cues still wait for a press, and the stock vibes have no background cue (`vibes/groups.clj:289`), so AUTO alone lights nothing
- **Verdict:** can't here from the grid. The button named AUTO is a trap
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### A14. Play a list of shows, one after another, round and round
- **Job:** a venue runs its shows all evening with nobody at the desk
- **BEYOND, 9 inputs for two shows** (counted from pictures): Playlist, then Add, the file and Open for each, Loop, Play. `7FTJy4leYBw 0:46-1:36`, 2020
- **Here:** double-click a show and it plays to its end, then dark. **Next show** is a button to press (`events/handlers/shows.clj:539`; nothing else sends it), and Loop repeats one show. The table's order is a sort, not a running order. Workarounds: copy the shows into one long timeline, or have another program send timecode
- **Verdict:** can't here
- **How often:** every day in an installation, seldom on tour
- **A walk could try it:** yes
- **Already tracked:** no. `2026-12-15-beyond-gaps` counts playlists as covered by timecode, which needs a second program

### A15. Start a show at a set time of day
- **Job:** the fountain show starts at 18:46
- **BEYOND, about 24 inputs** (counted from pictures): add the show, set it to preload, write a five-line script that waits for the time. `0soJBvvAgvk 0:14-2:50`, 2014
- **Here:** nothing reads the time of day. Another program can send OSC or MIDI to a show's learned control
- **Verdict:** can't here, and it is work there too
- **How often:** seldom
- **A walk could try it:** yes, though BEYOND's way is no model
- **Already tracked:** no

### A16. Send what plays to another part of the rig
- **Job:** the same cues, on the left lasers only for this verse
- **BEYOND, 1 input, 1 to go back** (from narration): pick the group in the preview; it overrides where cues are set to go. `E_rfLkjUojY 0:06-0:27`, 2024. Groups must be made and in use
- **Here, 3 inputs, 2 to go back** (read, not run): Zone Groups tab, **Show default target**, **Left**. `views/tabs/zones.clj:367`
- **Verdict:** about the same for a new project's cues. Here a cue or column with its own target ignores it (a Reroute cell moves those, in about 7), it edits the show, and SHOW LOCK refuses it (`events/show_lock.clj:39`)
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### A17. Rest one laser
- **Job:** drop laser 2 out and bring it back
- **BEYOND, 1 input** (from narration): its mute button on the controller. `TlomGYn05r0 0:17-0:34`, 2014
- **Here, 2 inputs** (read, not run): Projectors tab, **On**. `views/components/rig_strip.clj:305`
- **Verdict:** about the same. Under SHOW LOCK it is refused here, and BEYOND can also swap muted and lit lasers on the beat
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### A18. Say where every cue goes
- **Job:** a new rig: all the cues should draw there
- **BEYOND, about 8 inputs** (from narration): Edit, select the workspace, right-click, properties, Destination, move the zone over (2), close. `4s08c5LwmFk 4:14-4:40`, 2020
- **Here, 0 inputs for all lasers, 3 for one group** (read, not run): a cue with no target draws on All; else as A16
- **Verdict:** easier here. One setting stands behind every cue, and columns can have their own
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### A19. Match the tempo by hand, then halve it
- **Job:** tap along, then slow the look down for the break
- **BEYOND, 4 taps, then 2 inputs** (from narration): Space or the BPM window; right-click it, then half. `4s08c5LwmFk 1:56-2:11`, 2020
- **Here, 4 taps, then 2 inputs** (read, not run): **TAP**; click the BPM field, type half. `views/toolbar.clj:73`
- **Verdict:** about the same, but you do the sum. Space, BEYOND's tap key, stops the show here
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no

### A20. Take the tempo from the music
- **Job:** nobody has to tap
- **BEYOND, 5 inputs** (counted from pictures): right-click BPM, PangoBeats, pick the sound input (2), start. `yl3eorIEP0E 0:36-1:45`, 2026
- **Here:** the app listens to no music. It follows Ableton Link or MIDI Clock from another program
- **Verdict:** can't here, by choice. The README points to a tool that finds the tempo, but I found no OSC address that sets the BPM, so that tool must reach the app by another way
- **How often:** every show for a one-person crew
- **A walk could try it:** no, it needs sound
- **Already tracked:** a README non-goal

### A21. Put a word up now
- **Job:** someone asks for "HAPPY BIRTHDAY" in the air
- **BEYOND, 4 inputs** (counted from pictures): Quick Text tab, the box, type, **Show it now**. `XYd7GnbQYtw 0:41-1:01`, 2020
- **Here, 8 inputs** (read, not run): scroll to the empty row, double-click a cell, Text tab, **Text**, the box, type, Close, click the cell. `views/components/preset_bank.clj:12`
- **Verdict:** much easier there, only just: half the inputs. What you make here is already a cue
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### A22. Keep what is playing now as one cue
- **Job:** two cues look great together; save the pair on one button
- **BEYOND, 3 inputs** (counted from pictures): Quick Capture tab, Capture, drag the result to a cell. It keeps zones and effects too. `XYd7GnbQYtw 1:52-2:08`, 2020
- **Here, about 10 inputs for two cues** (read, not run): right-click the first, **Copy Cue**; scroll, right-click an empty cell, **Paste Cue**; Alt-click the second, select all, copy; Alt-click the new cue, paste. `views/components/grid_cell.clj:336`, `views/components/list.clj:547`
- **Verdict:** much easier there. Effect cells that are on aren't kept here
- **How often:** often, in rehearsal
- **A walk could try it:** yes
- **Already tracked:** no. `2026-12-15-beyond-gaps` calls Capture covered by a cue with several items, which is this route

### A23. Turn everything blue
- **Job:** match the lighting desk's colour, now
- **BEYOND, 2 inputs** (counted from pictures): QuickFX tab, the blue effect. `Jd6a4Rdlwwg 0:40`, 2016
- **Here, 2 inputs** (read, not run): Effects tab, **Blue**. A new project has it (`resources/default-show/content.edn`)
- **Verdict:** about the same
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no

### A24. Swap the palette of every cue, keeping several colours
- **Job:** the designer calls "pink and cyan" and every look follows
- **BEYOND, 1 input after preparation** (from narration): a palette button. It needs a workspace whose cues are all coloured from shared channels. `dtYafLfp2WA 17:57-19:34`, 2025
- **Here:** colours are saved in each cue. An effect cell can paint all of them one colour or one chase, or turn every hue together
- **Verdict:** can't here
- **How often:** often on designed shows
- **A walk could try it:** yes, though BEYOND's preparation is long
- **Already tracked:** no

### A25. Run the cues from a phone
- **Job:** walk the room and check each look from the floor
- **BEYOND, 2 inputs** (counted from pictures): open the phone app, tap the computer's name. The phone then shows the cue pictures, blackout and live sliders. `0vSq9j4oa4Y 0:53-1:50`, 2024. The app must be installed
- **Here, about 30 inputs for eight cues** (read, not run): Settings tab, **Start Server**; in TouchOSC the address, the port and a layout; then 3 for each cue. `views/components/osc_settings.clj:79`
- **Verdict:** much easier there. The phone here shows blank buttons: the app sends no OSC back and has no web page (BEYOND's own is `2LZLDUeXqIA`, 2026)
- **How often:** often, at setup
- **A walk could try it:** no, it needs a network and a phone
- **Already tracked:** OSC feedback, `plans/2026-12-09-protocols/01-phase-p1-midi-osc-ilda.md` S7; a phone page, no

### A26. Another program's button plays a cue
- **Job:** a TouchOSC or QLab button fires this look
- **BEYOND, about 8 inputs** (from narration): the OSC settings, enable input, OK; open the server's list to find the address, then type it in the other program. `rTU9iOy_H2g 1:06-5:46`, 2018; `c3Nc-s-QORw 0:22-1:16`, 2020
- **Here, 6 inputs** (read, not run): Settings tab, **Start Server**, Grid tab, right-click the cue, **Learn Control…**, press the other program's button
- **Verdict:** easier here: any address will do, and nobody looks one up
- **How often:** seldom
- **A walk could try it:** no, it needs a network
- **Already tracked:** no

### A27. Bring in a look from another page
- **Job:** tonight needs a cone, and the cones are elsewhere
- **BEYOND, 2 inputs** (from narration): the page, the cue. `4s08c5LwmFk 3:02`, 2020
- **Here, 4 inputs** (read, not run): **Browser**, scroll to the examples, open one, its play-on-the-lasers button. Dragging it onto a cell keeps it. `views/components/audition_view.clj:209`
- **Verdict:** about the same. The laser button is off until Stream is on
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### A28. Leave the desk so nobody can touch it
- **Job:** the show runs while the operator eats
- **BEYOND, 2 inputs once a password is set** (from narration): the System menu, Lock Screen. `9Ko0fRa_dW8 0:03-0:29`, 2024
- **Here, 2 inputs for something weaker** (read, not run): Perform tab, **SHOW LOCK**. It refuses edits; cues, Stop and Stream still work, and one click unlocks it. `events/show_lock.clj:18`
- **Verdict:** can't here. SHOW LOCK is for the operator's own slips, and good at that
- **How often:** seldom
- **A walk could try it:** yes
- **Already tracked:** no

### A29. Find a command by its name
- **Job:** "where do I change that?"
- **BEYOND, 3 inputs** (from narration): the search button, type, click the result, which opens the place. `ryhqIfsn3Po 3:20-3:57`, 2023. A list of all shortcuts can be read and changed, `gcjyymkvjH8 0:15`, 2024
- **Here:** no search over the app, and no list of shortcuts in it: they are in the README, menus and tooltips
- **Verdict:** can't here. Eight tabs need it less
- **How often:** seldom
- **A walk could try it:** yes
- **Already tracked:** no

### A30. Follow Ableton's tempo
- **Job:** the band's laptop leads
- **BEYOND, 2 inputs** (from narration): right-click BPM, Ableton Link. `-HrNeaq8RNQ 0:22-0:50`, 2024
- **Here, up to 3 clicks on one button** (read, not run): the toolbar's Link button connects, turns Link on, then follows. `views/toolbar.clj:130`
- **Verdict:** about the same. The tooltip says what the next click does
- **How often:** often
- **A walk could try it:** no, it needs a network
- **Already tracked:** no

## Worth walking

1. **A3, change everything that plays at once.** With three cues up, make the whole picture small and dim for eight beats, then bring it back. Will they try to drag the Intensity meter?
2. **A1, a ripple across four lasers.** Make one moving cue run down the line, each laser a beat after the last. Give the rig four lasers.
3. **A14, two shows on repeat.** Leave two shows playing in turn until told to stop, with no touch between them. Will they notice it goes dark after the first?
4. **A9, eight cues on eight keys.** Play the top row from the keyboard, in time. The cost is the repeating.
5. **A5, stab a cue.** Make every cue in a row show only while the mouse is down. The Trigger list in the toolbar is where they will look, and it hasn't got it.

Next in line: A22 (save the pair on one button) and A13 (let it play by itself, where AUTO misleads).

## Lessons with nothing to compare

- `3xnh0_XYC8Y`: introduces one operator's equipment
- `uQhmhI1S-3E`: building a cue belongs to the lessons on making content; its on-screen brightness slider is A3
- `hvpi6l0POHU`: a performance with captions; its moves are A3, A4 and A6
- `LormCBSQW6w`, `f3k8TaGsaWU`: demo reels
- `mGptA2-feTM`: Q-Shift again (A1)
- `dxZ9sQFMiYs`: an advert for A20
- `JahvlYFzmvI`: installing files for Pangolin's own console
- `BZHppCRiG88`: remote desktop from a phone, which would work with any program
- `nzzWUtfD2Nc`: copying cues to an FB4's card
- `k3mWnC5XdE8`: tapping, auto tempo and timecode with almost no words (A19, A20)
- `j7B6iP_PhD4`: effect settings from a lighting desk; it needs DMX input, tracked in `plans/2026-12-09-protocols/03-phase-p3-dmx-artnet-sacn.md`
