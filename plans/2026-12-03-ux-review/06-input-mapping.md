# UX review 06: Controllers and input mapping
**Status:** Review (2026-12-03)   **Last verified against:** 426648c2

Paths are under `src/laser_show/` unless they start with `debug-output/`, `plans/`, `test/` or `README.md`. Screenshots are under `plans/2026-12-03-ux-review/screens/@3feab830`.

## 1. Summary

The learn flow itself is now sound. There is one attempt at a time, it can be cancelled, it gives up after 30 s with a notice, and a learn's press never fires the key's old binding. **Learn all** binds the five vibe keys in five presses. But Kai can't see his mapping anywhere. No screen lists the bindings, the controller gets no lights back, gamepad and default-mapped OSC controls are labelled with raw EDN or with nothing, and Identify says what a control sends but not what it does. Mapping a pad grid takes a right-click for every cell and starts over in every new project. MIDI devices, the channel filter, the OSC server, its port and its mappings all reset at every launch. During a show, a forgotten learn swallows the next press from any controller and moves that control off whatever it played; pressing Escape to cancel the learn also stops the show. An unplugged APC40 still shows ✓, and a MIDI CC modulator set to "Channel 1" ends up following the APC40's second track fader once that fader has moved.

## 2. Persona and method

**Kai** is a controllerist who runs the whole show without the mouse:
- an **Akai APC40**: clip pads for cues and effect cells, five pads for the vibe keys, faders and knobs;
- a **TouchOSC** tablet over OSC;
- a few **keyboard** keys as backup.

Kai sets up at home, plays in the dark, and expects the hardware to say what each pad does, the way Ableton's Session View does on an APC.

**Journeys walked (in code and screenshots):**
- (a) Bind a pad to a cue and a pad to an effect cell, bind the five vibe keys and the two faders, choose momentary or toggle, and bind a knob to an effect parameter.
- (b) See every binding at once, find conflicts, change or remove a binding.
- (c) Set up MIDI devices and channels, the OSC server and its mappings, the keyboard switch and the gamepad.
- (d) Move the mapping to another project or machine.
- (e) During the show: controller feedback, unplugging and replugging, Identify, and what a learn in progress looks like and how it is cancelled.

**Screenshots, all looked at:**
- `dialogs/trigger-editor.png`, `menus/grid-cell-filled.png`, `menus/grid-cell-empty.png`, `menus/effect-cell-filled.png`, `menus/effect-cell-empty.png`;
- `populated/settings-full.png`, `extra/settings-full-with-osc-defaults-and-cdjs.png`;
- `populated/vibes.png`, `small-1280x800/vibes.png`, `extra/vibes-full.png`;
- `populated/perform.png`, `populated/perform-hit-held.png`, `small-1280x800/perform.png`;
- `extra/grid-learn-in-progress.png`, `extra/grid-cell-menu-while-learning.png`, `extra/open-broken-project.png` (to see how notices show at 1280 px).

**Code read:**
- `input/{router,learn,events,midi,osc,gamepad,devices,keyboard,store}.clj`;
- `events/handlers/{input,input_mapper,triggers,vibes,grid}.clj`, `events/show_lock.clj`, `events/core.clj` (learn effects);
- `views/components/{trigger_bank,midi_settings,osc_settings,keyboard_settings,identify_input,vibe_controls,vibe_pads,zone_map_pads,grid_cell,modulator_param_control}.clj`, `views/dialogs/cell_trigger_editor.clj`, `views/{keys,key_triggers}.clj`, `views/tabs/perform.clj`, `views/components/title_bar.clj` (Escape);
- `animation/modulators.clj`, `animation/modulator_evaluators.clj` (MIDI CC, OSC and Fader), `vibes/faders.clj`;
- `state/{persistent,history,domains}.clj`;
- `README.md:118-130`.

**Prior work, checked against today's code:**
- `plans/2026-11-07-improvement-review/05-input-triggers.md@e842569c`:
  - **Fixed:**
    - F1: channels 2–16 work (`input/midi.clj:53-72`).
    - F2: the enable keys.
    - F3: disconnect detaches (`input/midi.clj:146-159`).
    - F5: an unmapped OSC address is a trigger (`input/osc.clj:112-120`).
    - F9/F10: learn (reactivity plan 24, `input/learn.clj`).
    - F13: momentary release, now `:grid/release-cell` (`events/handlers/triggers.clj:98-100`).
    - F17: keyboard source (`views/key_triggers.clj`).
    - Most of F4 (gamepad diffing, daemon thread, router).
  - **Still open:**
    - F4's last bullet: bindings key on the gamepad's slot.
    - F6: OSC value parsing (`input/osc.clj:68-75`).
    - F7, in part: no defaults at start, and the old server closes before the new one opens (`input/devices.clj:174`).
    - F18: velocity unused.
    - **F19**: channel numbering, see IN-3.
    - **F20**: nothing about input is saved, see IN-4.
- `01-views-ui.md` F23 (hex status colours) is still open in these files (§6).
- P1 (pads say "Right-click to learn a control") is still open (`populated/perform.png`).
- A4 (controller mirror) and C3 (Launchpad mirror) are not built: nothing in `src/` sends MIDI or OSC.

## 3. Findings

**IN-1 · A learn takes the next press from any controller, on any tab, and silently moves that control off whatever it played** (High · seen + code · new)
- **What Kai meets:** **Learn Trigger…** on B3 puts an orange border and a small LEARN badge on that one cell (`extra/grid-learn-in-progress.png`). Nothing else changes: the status bar still says "Playing: …" and Perform shows nothing.
- **Why it behaves this way:**
  - The attempt lives until the show changes. Switching tab doesn't end it (`events/handlers/input.clj:626-638`), and only the 30-s deadline does (`input/learn.clj:25-27`).
  - While it waits, every note-on or button press from every source is marked `:learn-only?` (`input/router.clj:134-149`) and plays nothing (`events/handlers/input_mapper.clj:102-112`).
  - The first press is bound to B3, and the key's old binding is overwritten in the same step (`events/handlers/input.clj:554`, `:573`). The only trace is the undo label "Learn Trigger (replaces HIT)" (`:581-583`). No notice appears.
  - Learn all refuses only keys taken earlier in the same run (`:558`, `:563-566`). A key a cue already uses is taken over silently.
- **The show lock doesn't help.** Learning always goes through (`events/show_lock.clj:11`, and no `:input/*` event is in `blocked-events` `:34-108`), yet **Clear control** for a vibe key is refused (`:48`). Under the lock, a learn can take away HIT's key, but Clear can't.
- **Why it matters:** Kai starts a learn, gets distracted, goes to Perform and hits HIT. Nothing plays, and from then on HIT's pad plays B3. He finds out mid-set.

**IN-2 · Escape cancels a learn and also stops the show** (High · code · new)
- **What Kai meets:** in the main window, Escape is the usual way to cancel a learn.
- **Code:** `input/keyboard.clj:48-49` cancels the learn but doesn't consume the key ("Escape remains a UI command, even when it cancels a learn"). The hidden **Stop (blackout)** item's Escape accelerator then runs `:transport/stop` (`views/components/title_bar.clj:156-163`).
- **Why it matters:** cancelling a re-learn with Escape during a set blacks the show out. Play brings it back, but the room has already seen it. Changing this touches a stop control, so it **needs the owner's yes** (§8 Q3).

**IN-3 · A MIDI CC modulator reads the wrong channel (05 F19, still open, now in the UI)** (High · code · 05 F19)
- **What Kai meets:**
  - Identify says "Detected MIDI Ch 1 CC 7", counting channels from 1 (`views/components/identify_input.clj:20`).
  - In the effect editor, Kai turns on a parameter's ∿, picks **MIDI CC** and types Channel 1, CC 7. The field runs from 1 to 16 (`animation/modulators.clj:123-128`). Nothing can be learned here: the type has only number fields (`:324-333`).
- **Code:**
  - The store keys channels from 0, as `[:midi 0 7]` (`events/handlers/input_mapper.clj:45`).
  - `eval-midi` reads `[:midi channel cc]` first, falling back to channel 0 only while that key has never been written (`animation/modulator_evaluators.clj:216-232`).
  - So "Channel 1" follows physical channel 2 once anything has sent that CC there, "Channel 2" follows channel 3, and "Channel 16" follows nothing.
  - Tests pin this guess (`test/laser_show/animation/effects_test.clj:636-638`).
- **Why it matters:** an APC40's eight track faders all send CC 7, on channels 1–8. A parameter set to "Channel 1, CC 7" follows fader 1 until fader 2 moves, then follows fader 2. No error appears.

**IN-4 · Controller setup is lost at every restart, and OSC bindings learned through Load Defaults stop matching** (High · code · 05 F20)
- **What Kai meets:** after every launch, Kai has to:
  - **Refresh** and **Connect** the APC40;
  - retype the channel filter;
  - **Start Server** for OSC;
  - click **Load Defaults** again;
  - switch keyboard triggers off again if he wants them off: the switch comes back on at every launch.

  None of it is saved. The app never auto-connects MIDI or starts OSC (`app.clj:244`, `:280-286`).
- **Code:**
  - The live settings are at `[:backend :input …]` (`state/domains.clj:561-581`), which `persistent-state-mapping` never saves (`state/persistent.clj:71-90`).
  - The `[:config :midi]` and `[:config :osc]` slots are saved with the project but nothing reads or writes them (`state/domains.clj:302-305`).
- **The OSC trap:**
  - With the defaults loaded, `/grid/1/1` is "Note 0", so the learned key is `{:source :osc :channel 0 :note 0}` (`input/osc.clj:101-104`, `events/handlers/input.clj:483-484`).
  - After a restart without Load Defaults, the same button arrives as `{:source :osc :id "/grid/1/1"}` (`input/osc.clj:112-120`) and plays nothing.
  - It also fails the other way round: a key learned before Load Defaults stops matching after it.
- **Why it matters:** a dead TouchOSC page at soundcheck, and nothing on screen explains why.

**IN-5 · No screen shows all the bindings, and nothing says what a pad does** (High · seen + code · new)
- **What Kai meets:**
  - The trigger editor lists one cell's keys at a time (`dialogs/trigger-editor.png`).
  - The grid shows only "⚡" (`views/components/grid_cell.clj:199-207`), and cell tooltips leave out the keys (`:92-99`, `:248-255`).
  - The vibe keys and faders are listed on the Vibes tab (`populated/vibes.png`). Map and pattern pads list theirs on the pad.
  - Identify reports the control, never its binding (`views/components/identify_input.clj:30-38`).
- **Code:** only `views/dialogs/cell_trigger_editor.clj:17` (one cell) and `views/components/keyboard_settings.clj:21` (overridden shortcuts) read the whole trigger map.
- **Why it matters:**
  - To answer "which of my 40 pads are mapped, and to what?" Kai has to open 64 dialogs.
  - Conflicts can't be seen, because the map holds one action per key and a learn silently replaces it (IN-1).

**IN-6 · A pad grid is mapped one cell at a time, again in every new project** (High · seen + code · new)
- **What Kai meets:**
  - A cell is right-click → **Learn Trigger…** → press: 3 actions (`menus/grid-cell-filled.png`). That's about 96 actions for the 32 cue cells and as many again for the effects grid.
  - The quick path always binds **Follow**, because the target has no behaviour (`events/handlers/input.clj:474-477`). A while-held cell needs the dialog: right-click → **Configure Triggers…** → Behavior → **While held** → **Learn Next Input** → press → **Close** (7 actions, `views/components/trigger_bank.clj:144-186`).
  - There is no batch learn, Map mode or template.
  - Bindings are saved with the show (`README.md:128`), and a new project starts with none (`state/domains.clj:308`).
- **Bindings follow the cue, not the pad:**
  - Dragging a cue takes its pad with it (`events/handlers/grid.clj:153-154`).
  - **Clear Cell** unbinds the pad (`:205`, `events/handlers/effects.clj:58`).
  - So a pad layout that mirrors the grid drifts as the grid is edited.
- **Why it matters:** this is Kai's core setup task, and it costs the most time. Pre-mapping empty cells does work (`menus/grid-cell-empty.png`).

**IN-7 · The controller gets no feedback: the pads light only on screen (A4 and C3 not built)** (High · seen + code · A4, C3)
- **What Kai meets:** pads light on screen while held (`populated/perform-hit-held.png`), and cells light while playing. The APC40 stays dark, and TouchOSC shows no labels or states.
- **Code:** there is no MIDI output or OSC client anywhere in `src/`. `input/midi.clj` opens inputs only (`:161-183`), and `input/osc.clj` runs a server only.
- **Why it matters:** without lights Kai has to look at the laptop. Every controller he knows (r03 §3 #1) shows empty, loaded, playing and queued on the pads, and the designs call for that same light language on the screen and the hardware (A4 `A-instrument.md:51-55`, C3 `C-set-grid.md:45-49`).

**IN-8 · Unplugging and replugging isn't noticed, and the status still shows ✓** (High · code, partly inferred · new)
- **What Kai meets:** Perform says "MIDI: APC40 ✓" (`views/tabs/perform.clj:177-182`). That holds in three cases where it shouldn't:
  - **MIDI switched off:** turning MIDI off keeps the connected devices (`events/handlers/input.clj:86-92`), and the handler drops every message (`input/midi.clj:121`).
  - **The APC40 unplugged:** the device list changes only when a request comes in (`input/devices.clj:119-148`), and nothing polls it.
  - **The APC40 plugged back in:** its row still reads **Disconnect**, because the card looks it up by name (`views/components/midi_settings.clj:52-56`). The hidden fix is Refresh → Disconnect → Connect (`input/devices.clj:137-139` handles a replug under the same name).
- **Perform shows no OSC or gamepad status at all.**
- **Inferred:**
  - Java Sound's hot-plug support varies by OS. On macOS, a device plugged in after start may not be listed until the app restarts. This needs a hardware check.
  - A While-held cell held at the moment of an unplug stays on: retiring holds runs only on a disconnect from the UI (`events/handlers/triggers.clj:282-308`), and the 60-s watchdog covers vibe keys only.

**IN-9 · Learn means "add" on a cell but "move" on a vibe key, map pad or fader, and those keep one control** (Med · code · new)
- **Code:**
  - A cell keeps every key it is given.
  - A vibe key, a zone-map pad, a pattern pad and the Zone step key keep one key (`events/handlers/input.clj:506-510`, `:571-572`).
  - A fader keeps one control, and that control drives only that fader (`:597-598`).
  - The Vibes rows still print a list (`views/components/vibe_controls.clj:42-45`).
- **Why it matters:**
  - Kai can't keep a keyboard key as a backup for HIT: learning **J** removes the APC40 pad.
  - Changing a cell's pad takes a Learn plus a Remove in the dialog.
  - Allowing several keys per role changes what the trigger map means, so it is Tier 2.

**IN-10 · Some bindings are labelled with raw EDN or with nothing, and a binding doesn't name its device** (Med · code · 05 F4)
- **The labels:**
  - **Gamepad:** a button binding shows `{:source :gamepad, :id [0 :a]}`, and the test expects exactly that (`views/components/trigger_bank.clj:48`, `test/laser_show/views/components/trigger_bank_test.clj:11-12`, id from `input/gamepad.clj:66-68`).
  - **OSC address that a default mapping makes a note:** the label is "OSC " followed by nothing, because the key has no `:id` (`views/components/trigger_bank.clj:46`).
  - **OSC `/play`:** the label reads "OSC :play".
  - These labels appear on Perform's pads (`views/components/vibe_pads.clj:139-145`), the Controls rows (`views/components/vibe_controls.clj:44`), the map pads (`views/components/zone_map_pads.clj:85-88`) and the trigger editor. Not captured.
- **Identity:**
  - A MIDI binding's key is `{:source :channel :note}` with no device (`events/handlers/triggers.clj:30-40`), so two controllers that send Ch 1 Note 36 play the same thing.
  - Gamepad bindings key on the controller's slot (`input/gamepad.clj:114-125`; 05 F4 last bullet).

**IN-11 · The channel filter counts channels 0–15 while every label counts 1–16, applies only on Enter, and silently drops what it can't read** (Med · seen + code · 05 F19)
- **What Kai meets:** the field's hint says "(comma-separated, 0-15)" (`populated/settings-full.png`; `views/components/midi_settings.clj:173`).
- **Code:**
  - The filter compares the raw channel (`input/midi.clj:126-130`) and runs only from `:on-action`, so only on Enter (`views/components/midi_settings.clj:167-171`).
  - Text it can't parse (for example "1-8") turns into all channels (`:68-76`).
- **Why it matters:** Kai types "1" for channel 1, the filter keeps only channel 2, and the APC40's channel-1 pads go dead.

**IN-12 · Three layers decide what a press does, and the trigger editor shows none of the resolved values** (Med · seen + code, one point inferred · new)
- **What Kai meets:**
  - The toolbar's **Trigger: Default / Toggle / Retrigger** (`views/toolbar.clj:69-103`).
  - The cue's own mode (`views/dialogs/cue_chain_editor.clj:436`).
  - The binding's "Follow the cue's mode (toggle or retrigger)" or "While held" (`dialogs/trigger-editor.png`; `views/components/trigger_bank.clj:20-37`). The editor never says which mode this cue is actually in.
- **Code:**
  - A behaviour applies to all of a cell's keys (`events/handlers/input.clj:689-697`).
  - The quick Learn adds a Follow key next to While-held ones (IN-6), and the editor then shows whichever binding the map's hash order finds first (`:375-376`).
- **Inferred:** a TouchOSC toggle button sends 1, then 0. Under Follow, the 0 is a release (`input/osc.clj:118`), so it takes two taps to turn the cue off.

**IN-13 · Several things can't be put on a controller: Play/Stop, tap tempo, a chosen vibe, AUTO, SHOW LOCK, Stream, a show** (Med · code · new)
- **Code:**
  - The engine already has `:stop-all`, `:tap-tempo`, `:toggle-show` and `:vibe-select` (`events/handlers/triggers.clj:131-134`, `:172-184`).
  - Only cells, the five vibe keys, the two faders and the map and pattern pads have a Learn: `:input/start-learn` is sent only from `views/components/{grid_cell,trigger_bank,vibe_controls,vibe_pads,zone_map_pads,pattern_pads}.clj`.
  - A CC button or a program change can't be learned as a press (`input/learn.clj:62`; `events/handlers/input.clj:479-487`).
- **Why it matters:** the APC40's Play, Stop and Tap Tempo buttons can't be used (Space and Escape on the keyboard still work), and AUTO, SHOW LOCK, Stream and picking a particular vibe need the mouse. (`:blackout` still maps to `:transport/stop`, `events/handlers/triggers.clj:173`, 05 F13. No view can bind it.)

**IN-14 · OSC address mappings show 5 of 36 rows, can't be added or edited, and Load Defaults replaces them all** (Med · seen + code · 05 F6/F7)
- **What Kai meets:** after Load Defaults, a 150-px list shows 5 of 36 rows (`extra/settings-full-with-osc-defaults-and-cdjs.png`; `views/components/osc_settings.clj:207-211`), each with a tiny ×.
- **Code:**
  - There is no add or edit handler (`events/handlers/input.clj:752-761`).
  - Load Defaults replaces every mapping (`input/osc.clj:214-218`). Removing one isn't undoable, because `:backend` isn't a document root (`state/history.clj:68-71`).
  - "/play → Trigger play" plays nothing until it is learned (`input/osc.clj:57-62`).
  - The card shows the port but not the computer's address, which TouchOSC needs (`views/components/osc_settings.clj:166-171`).
  - Integer and boolean values are misread (05 F6, `input/osc.clj:68-75`).

**IN-15 · The faders jump: no pick-up** (Med · code · r03 §4)
- **Code:**
  - Intensity is full until the fader first moves (`README.md:187`).
  - From then on the slot takes the control's absolute value (`vibes/faders.clj:27-39`). Nothing waits for the control to reach the current level.
- **Why it matters:** a fader left at the bottom blacks the show out on its first touch. That is the "values jump" complaint in r03 §4.

**IN-16 · The gamepad has no settings page: it can't be turned off, and nothing says one is connected** (Med · code · 05 F4)
- **Code:**
  - The poller starts at launch, switched on (`app.clj:285-286`).
  - `:input/gamepad-enable` and `:input/gamepad-disable` exist (`events/handlers/input.clj:767-768`), but no view sends them.
  - `README.md:124` says only "learn a button like any other control".
- **Why it matters:** an idle gamepad left on the desk can fire whatever is bound to it, and Kai can't tell whether one is detected.

**IN-17 · Identify is a one-shot, and its button is greyed out with no reason** (Low · seen + code · new)
- **What Kai meets:** "Identify MIDI input" is greyed out until an input is connected or the server listens (`populated/settings-full.png`; `views/components/identify_input.clj:56`, `events/handlers/input.clj:337-347`).
- **Code:** it catches one input and then stops (`views/components/identify_input.clj:30-38`). There is no live monitor or "last input" line.

**IN-18 · Bound keys silently stop working while a text field has focus** (Low · code + inferred · new)
- **Code:**
  - Keys go to the text field (`views/keys.clj:9-17`, `input/keyboard.clj:51-52`), as `README.md:130` documents.
  - After Kai types a BPM and presses Enter, the field probably keeps the focus (`views/toolbar.clj:116-139`). His HIT key then types "j" into it.
- **Why it matters:** Perform doesn't show that the keys are paused.

**IN-19 · One action has five names; "…" promises a dialog that never opens; "Target:" means the cue** (Low · seen + code · P1)
- **What Kai meets:**
  - Learn is called **Learn Trigger…** (`menus/grid-cell-filled.png`), **Learn control…** (pad menus), **Learn** (`populated/vibes.png`) or **Learn Next Input** (`dialogs/trigger-editor.png`). Removing is called Clear Triggers, Clear control, Clear, Remove or Clear All Triggers.
  - **Learn Trigger…** opens no dialog.
  - The editor's "Target: Left / Right" (`views/dialogs/cell_trigger_editor.clj:43-45`) is the cue's name. Elsewhere in the app, "target" means where a cue draws.
  - The pads still say "Right-click to learn a control" (P1, `populated/perform.png`).

**IN-20 · At 1280 × 800 the Faders block on the Vibes tab is cut off** (Low · seen · new)
- **What Kai meets:** MORPH's row is half hidden, and **Add master intensity** and **Add Morph** are below the fold (`small-1280x800/vibes.png` vs `populated/vibes.png`). The left column is a 300-px scroll pane (`views/tabs/vibes.clj:385-396`).

## 4. What works well (keep these)

- **Learn is one clean attempt** (reactivity plan 24):
  - every capture, timeout or cancel names the attempt it belongs to (`events/handlers/input.clj:383-436`);
  - it ends with a notice (`:512-522`);
  - the learn's own press never fires the old binding (`input/router.clj:146-148`).
- **Learn all** walks HIT → BLACKOUT and says whose key a refused press is (`views/components/vibe_controls.clj:66-100`).
- **Fader learn needs about 10 steps of real travel**, so noise and buttons don't bind (`input/learn.clj:29-32`, `:65-78`).
- **Releases follow the press that started them:** the press played its binding at the time, and the release ends that, even if the key has been re-bound since (`events/handlers/triggers.clj:235-263`).
- **Holds are let go when releases can't come:** on a disconnect, MIDI or OSC switched off, an OSC port move, or All Notes Off (`:282-308`, `events/handlers/input_mapper.clj:84-89`). Losing window focus releases held keys (`views/key_triggers.clj:26-33`, `:74-75`).
- **The keyboard policy is careful:**
  - text fields and editors keep their keys, and Escape can't be bound;
  - Settings lists the shortcuts a binding overrides (`views/components/keyboard_settings.clj:20-56`);
  - the trigger editor flags such a binding (`views/components/trigger_bank.clj:51-65`).
- **Every binding edit is undoable and named** (`state/history.clj:24-26`, `events/handlers/input.clj:581-583`). Bindings follow a moved cue, and go when it is cleared, so no key is left dangling.
- **Device work runs on its own worker with request ids**, so a slow MIDI scan never stalls the UI (`input/devices.clj:1-32`).
- **Any TouchOSC button can be learned with no setup** (`input/osc.clj:112-120`).
- **Learning is visible on its target:** the orange border and LEARN badge (`extra/grid-learn-in-progress.png`).
- **Labels count channels from 1** ("MIDI Ch 1 Note 36", `views/components/trigger_bank.clj:44`).

## 5. Features that most need a better UX

**1. A Controls map, with a Map mode** (IN-5, IN-6, IN-9, IN-10, IN-19)
- **Problem:** no screen shows what is mapped, and mapping a pad grid takes a right-click per cell, again in every new project. Conflicts are settled by silently moving a key, and labels for gamepad and mapped-OSC controls are unreadable.
- **Sketch:**
  - **The list.** A **Controls** page (Settings, or its own window) lists every binding in a table: control ("APC40 · Ch 1 Note 53", "Key J", "OSC /1/push1", "Gamepad 1 A"), what it does ("Cue B3 Pulse square · while held", "HIT", "Fader 1 Intensity"), and Re-learn and Remove. Kai can filter by device.
  - **A live input line.** A line at the top shows the last input and highlights its row.
  - **Map mode** (View → Map controls). Every learnable target shows its control in a corner badge. Click a target and press a pad, and the next target in reading order arms itself. Shift keeps the same target, to add a second control. A **While held** switch in the mode's bar applies to the bindings that follow. A press that takes another target's key shows "was HIT's · Undo". Escape leaves Map mode.
- **Size:** M–L.
- **Tier:** 1 for the list and Map mode, because they read the trigger map and write it through the existing `:input/start-learn` (`events/handlers/input.clj:455-477`) without changing its format. Tier 2 to let a role or fader keep a second control (`:506-510`).
- **Related:** C moves the learn panels to "Settings ▸ Controllers" (`C-set-grid.md:112`); A3 puts a key field on each pad's back.

**2. Learn that can't hurt a running show** (IN-1, IN-2)
- **Problem:** a learn left waiting swallows the next press from any device and moves that control off what it played, and the only sign is on its target. Escape both cancels a learn and stops the show.
- **Sketch:**
  - A learn bar under the toolbar on every tab: "Learning a control for Cue B3 · 24 s · press any pad or key · ✕". The bar turns into a 10-s notice: "MIDI Ch 1 Note 53 now plays B3 (was HIT) · Undo".
  - **Needs owner's yes:**
    - Escape only cancels while a learn waits, and doesn't Stop.
    - Under SHOW LOCK, a learn that would replace a binding asks first, and Settings' MIDI off, Disconnect All, channel filter and Stop Server ask or are refused.
- **Size:** S–M.
- **Tier:** 0–1 for the bar and the notice (views, plus `events/handlers/input.clj:539-583`). Tier 2 for the show-lock part (planning guide item 5).
- **Related:** P8; `events/show_lock.clj:11`.

**3. Setup that survives a restart and tells the truth live** (IN-4, IN-8, IN-11, IN-14, IN-16)
- **Problem:** devices, the channel filter, the OSC server, port and mappings, and the gamepad are reset or invisible at every launch. The ✓ stays after an unplug or with MIDI off.
- **Sketch:**
  - **An input profile for this machine**, saved next to `rig.edn` (NEW): MIDI inputs to reconnect by name, the channel filter (1–16), the OSC port, whether to start it and its mappings, and the keyboard and gamepad switches. Launch reconnects them.
  - **A Controllers strip** on Perform and in Settings:
    - "APC40 ● 2 s ago", "OSC ● 192.168.1.20:9000 ● 0.4 s", "Gamepad ● Xbox 1", or "MIDI off".
    - Amber "APC40 gone · Reconnect" when the device worker polls the list and the device has vanished.
  - **OSC mappings** get Add and Edit, a list that grows with the card, and a Load Defaults that merges instead of replacing.
- **Size:** M.
- **Tier:** 2 (a new saved file).
- **Related:** 05 F20 and M2 (the worker is built, persistence isn't); `plans/2026-12-02-cdj-follow-gaps.md@5257d6b5` G1 (the same "retry and say why" pattern).

**4. Turn a knob and it moves the parameter: a learnable Control modulator** (IN-3, IN-15, part of IN-13)
- **Problem:** binding a knob to an effect parameter means typing a channel and CC that Identify reported. The channel is then read off by one, and a fader or knob jumps when it takes over.
- **Sketch:**
  - Add a **Control** type to the ∿ list with a **Learn** button. "Move a knob…" reuses the fader learn (`input/learn.clj:65-78`) and stores the control's input store key (`[:midi 0 48]`, `[:osc path]`, a gamepad axis).
  - It shows "APC40 Ch 1 CC 48" with a live meter, Min and Max, and a **Pick up** switch: the value takes over when the knob passes the current value. The two faders get Pick up too.
  - Old MIDI CC modulators keep working, and a migration fixes what their channel means.
- **Size:** M.
- **Tier:** 2 (saved effect chains, plus `state/migration.clj`).
- **Related:** 05 F19; r03 §4.

**5. Feedback on the controller** (IN-7)
- **Problem:** the APC40 and TouchOSC never show state, so Kai has to look at the laptop for what is playing, held or queued.
- **Sketch:**
  - MIDI out to each bound pad, in A4's and C3's light language: off = empty, dim = has a cue, lit = playing, blink on the beat = queued, and the role colour on the five vibe pads. It is sent only when something changes.
  - TouchOSC labels and toggle states sent back over OSC.
  - Templates (APC40 mkII, APC mini, Launchpad Mini) that also pre-bind the grid.
- **Size:** M–L.
- **Tier:** 2 (a MIDI-out device in `input/devices.clj` and saved templates).
- **Related:** A4 (`A-instrument.md:51-55`, `:107`); C3 (`C-set-grid.md:45-49`, `:101`); r03 §5 Q8.

## 6. Quick wins (Tier 0)

1. Gamepad buttons read "Gamepad 1 A" (`views/components/trigger_bank.clj:43-48`; update `test/…/trigger_bank_test.clj:11-12`).
2. OSC bindings show their address, never a bare "OSC " (`views/components/trigger_bank.clj:46`).
3. The channel filter uses 1–16, applies when the field loses focus (as the OSC port's commit-field does), and says when it can't read the text (`views/components/midi_settings.clj:63-76`, `:161-175`).
4. Perform's status says "MIDI off" when MIDI is switched off, and adds an OSC line ("listening on 9000", or "off") (`views/tabs/perform.clj:177-182`).
5. A notice when a learn replaces another binding ("… was HIT's, now cue B3 · Undo") (`events/handlers/input.clj:581-583`).
6. Cell tooltips list the cell's controls (`views/components/grid_cell.clj:92-99`, `:248-255`).
7. Identify says what the control does: "→ cue B3". Its disabled button gets a tooltip, "Connect a MIDI input first" or "Start the server first" (`views/components/identify_input.clj:30-38`, `:52-60`).
8. The trigger editor header says "Cue: Left / Right", and Follow names the cue's mode ("now: Toggle") (`views/dialogs/cell_trigger_editor.clj:43-45`, `views/components/trigger_bank.clj:32-34`).
9. One set of words: "Learn control", "Cancel learning", "Clear controls" (`views/components/grid_cell.clj:347-362`, `:504-519`; `views/components/trigger_bank.clj:133-138`, `:170-185`). Drop the "…" from Learn Trigger.
10. The Vibes rows say "Press a pad or key…" (`views/components/vibe_controls.clj:43`).
11. The OSC mappings list fills the card (`views/components/osc_settings.clj:207-211`).
12. Status dots use theme colours, not hex (01 F23, still open: `views/components/midi_settings.clj:24-27`, `views/components/osc_settings.clj:27-30`, `views/components/identify_input.clj:68`).
13. At 1280 × 800 the Faders block fits without scrolling (`views/tabs/vibes.clj:385-396`, `views/components/vibe_controls.clj:173-184`).

## 7. Screens not captured

- The MIDI card with a device listed and connected, and Perform's "MIDI: … ✓". Needs a virtual port (the macOS IAC Driver), then Refresh and Connect.
- A learn waiting on a Perform pad, on a Vibes row ("Press a key…", "Move a fader…"), and in Learn all ("Press the key for HIT (1 of 5)"). Dispatch `:input/start-learn` with `{:type :vibe :role :hit}`, or `:vibe/learn-all`, with the `:document-id`.
- The status bar at 1280 × 800 after a learn times out (wait 30 s).
- The trigger editor holding bindings: a MIDI key, a key flagged "Overrides built-in shortcut", and While held.
- Pads and Controls rows with a gamepad binding and an OSC note binding, to see IN-10 on screen. Write `{:source :gamepad :id [0 :a]}` → `{:type :vibe :role :hit}` and `{:source :osc :channel 0 :note 0}` → `{:type :vibe :role :accent}` into `[:config :input :trigger-map]`.
- Settings → Keyboard with an overridden shortcut.
- A parameter's ∿ modulator set to MIDI CC, OSC or Fader in the effect chain editor.
- Identify's result line ("Detected …", "No input received.").
- A real controller unplugged and plugged back in, on macOS and on Windows (needs hardware).

## 8. Questions for the owner

1. Should bindings belong to the project (today, `README.md:128`), to this machine and controller (like `rig.edn`), or both: a machine profile that a project can override?
2. May a vibe key or fader have a second control, for example the APC40 pad plus a backup keyboard key? It keeps V1's five keys but changes the trigger map's meaning (Tier 2).
3. Escape both cancels a learn and stops the show. May it only cancel while a learn waits?
4. Should SHOW LOCK refuse, or ask about, a learn that replaces a binding, and Settings' MIDI off, Disconnect All, channel filter and Stop Server? Today learning always works, but Clear is refused.
5. What does a saved MIDI CC modulator's `:channel` mean: 1-based, as the field says, or 0-based, as the evaluator guesses? It decides the migration.
6. Beyond the five keys, should controllerists be able to learn Play/Stop, Tap, a chosen vibe, AUTO, SHOW LOCK and Stream? The engine has `:tap-tempo`, `:stop-all` and `:vibe-select`. This is the 2026-11-21 README §5 Q2, "Five buttons, strictly?".
7. Is LED and OSC feedback (A4, C3) in scope, and which controller templates should come first: APC40 mkII, APC mini, Launchpad Mini?
8. Can unplug and replug be checked on real hardware on macOS and Windows, and added to `plans/2026-11-25-manual-checks.md`?
